package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Loans repaid in equal monthly installments (EMIs), each split into principal and interest. */
@Component
class Loans {
    static final BigDecimal LATE_FEE = new BigDecimal("100.00");
    private static final BigDecimal MINIMUM = BigDecimal.valueOf(1000);
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Notices notices;

    /** One EMI. Fee is added when it is missed. */
    record Installment(UUID loan, int no, LocalDate due, BigDecimal principal, BigDecimal interest, BigDecimal fee) {
        BigDecimal total() {
            return principal.add(interest).add(fee);
        }
    }

    Loans(JdbcTemplate db, Ledger ledger, Notices notices) {
        this.db = db;
        this.ledger = ledger;
        this.notices = notices;
    }

    static void checkTerms(BigDecimal amount, int months) {
        check(Set.of(3, 6, 12).contains(months), "Choose a loan term of 3, 6 or 12 months.");
        check(amount.compareTo(MINIMUM) >= 0, "Loans start at " + Ledger.money(MINIMUM) + ".");
    }

    /** The standard EMI formula: P × r × (1+r)^n ÷ ((1+r)^n − 1), with r as the monthly rate. */
    static BigDecimal emi(BigDecimal principal, BigDecimal yearlyRate, int months) {
        BigDecimal r = yearlyRate.divide(BigDecimal.valueOf(1200), MathContext.DECIMAL64);
        BigDecimal growth = BigDecimal.ONE.add(r).pow(months, MathContext.DECIMAL64);
        return principal.multiply(r).multiply(growth).divide(growth.subtract(BigDecimal.ONE), 2, RoundingMode.HALF_UP);
    }

    /** Creates the repayment plan when a loan is approved. The last installment absorbs rounding. */
    void start(Map<String, Object> loan) {
        UUID id = (UUID) loan.get("id");
        if (loan.get("term") == null) { // Requested before EMIs existed: one repayment within 90 days
            db.update("update instruction set due=bank_date()+90 where id=?", id);
            return;
        }
        BigDecimal outstanding = (BigDecimal) loan.get("amount"), rate = (BigDecimal) loan.get("rate");
        int months = ((Number) loan.get("term")).intValue();
        BigDecimal emi = emi(outstanding, rate, months);
        LocalDate start = ledger.today();
        for (int no = 1; no <= months; no++) {
            BigDecimal interest = outstanding.multiply(rate).divide(BigDecimal.valueOf(1200), 2, RoundingMode.HALF_UP);
            BigDecimal principal = no == months ? outstanding : emi.subtract(interest);
            db.update("insert into loan_installment(loan,no,due,principal,interest) values(?,?,?,?,?)",
                id, no, start.plusMonths(no), principal, interest);
            outstanding = outstanding.subtract(principal);
        }
        db.update("update instruction set due=? where id=?", start.plusMonths(months), id);
    }

    private List<Installment> unpaid(UUID loan) {
        return db.query("select * from loan_installment where loan=? and paid is null order by no", (r, i) -> new Installment(loan,
            r.getInt("no"), r.getObject("due", LocalDate.class), r.getBigDecimal("principal"), r.getBigDecimal("interest"), r.getBigDecimal("fee")), loan);
    }

    void payNext(UUID loan, String account) {
        var open = unpaid(loan);
        check(!open.isEmpty(), "This loan has no installments to pay.");
        pay(open.getFirst(), account);
    }

    private void pay(Installment i, String account) {
        check(ledger.available(account).compareTo(i.total()) >= 0, "Insufficient available funds.");
        postParts(i.loan(), account, i.principal(), i.interest(), i.fee());
        db.update("update loan_installment set paid=bank_date() where loan=? and no=?", i.loan(), i.no());
        if (unpaid(i.loan()).isEmpty()) settle(i.loan());
    }

    private void postParts(UUID loan, String account, BigDecimal principal, BigDecimal interest, BigDecimal fee) {
        ledger.post(loan, "Loan repayment", account, "Loans", principal);
        if (interest.signum() > 0) ledger.post(loan, "Loan interest", account, "Interest income", interest);
        if (fee.signum() > 0) ledger.post(loan, "Late fee", account, "Fee income", fee);
    }

    private void settle(UUID loan) {
        db.update("update instruction set state='settled' where id=?", loan);
    }

    private record Payoff(BigDecimal principal, BigDecimal interest, BigDecimal fee) {
        BigDecimal total() {
            return principal.add(interest).add(fee);
        }
    }

    /** Installments already due in full, plus the remaining principal with interest only for the days used. */
    private Payoff closing(UUID loan) {
        LocalDate today = ledger.today();
        BigDecimal principal = BigDecimal.ZERO, interest = BigDecimal.ZERO, fee = BigDecimal.ZERO, future = BigDecimal.ZERO;
        Installment next = null;
        for (var i : unpaid(loan)) {
            principal = principal.add(i.principal());
            fee = fee.add(i.fee());
            if (i.due().isAfter(today)) {
                if (next == null) next = i;
                future = future.add(i.principal());
            } else interest = interest.add(i.interest());
        }
        if (next != null) {
            int days = (int) Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(next.due().minusMonths(1), today));
            BigDecimal rate = db.queryForObject("select rate from instruction where id=?", BigDecimal.class, loan);
            interest = interest.add(Interest.simple(future, rate, days).min(next.interest()));
        }
        return new Payoff(principal, interest, fee);
    }

    BigDecimal payoff(UUID loan) {
        return closing(loan).total();
    }

    void closeEarly(UUID loan, String account) {
        Payoff p = closing(loan);
        check(p.principal().signum() > 0, "This loan has nothing left to pay.");
        check(ledger.available(account).compareTo(p.total()) >= 0, "Insufficient available funds.");
        postParts(loan, account, p.principal(), p.interest(), p.fee());
        db.update("update loan_installment set paid=bank_date() where loan=? and paid is null", loan);
        settle(loan);
    }

    /** Collects installments that are due. Returns how many were paid and how many were newly missed. */
    int[] collectDue() {
        int paid = 0, missed = 0;
        LocalDate today = ledger.today();
        for (var loan : db.queryForList("""
                select distinct i.id,i.owner,i.source from instruction i join loan_installment l on l.loan=i.id
                where i.operation='Loan' and i.state='approved' and l.paid is null and l.due<=bank_date() order by i.id
                """)) {
            UUID id = (UUID) loan.get("id"), owner = (UUID) loan.get("owner");
            String account = (String) loan.get("source");
            for (var i : unpaid(id)) {
                if (i.due().isAfter(today)) break;
                if (ledger.canPay(account, i.total())) {
                    pay(i, account);
                    notices.tell(owner, "Loan EMI " + i.no() + " of " + Ledger.money(i.total()) + " was paid from account " + account + ".");
                    paid++;
                    continue;
                }
                if (i.due().equals(today)) {
                    missed++;
                    notices.tell(owner, "Loan EMI " + i.no() + " of " + Ledger.money(i.total()) + " could not be collected. Add money today to avoid a late fee.");
                } else if (i.fee().signum() == 0) {
                    db.update("update loan_installment set fee=? where loan=? and no=?", LATE_FEE, id, i.no());
                    notices.tell(owner, "A late fee of " + Ledger.money(LATE_FEE) + " was added to loan EMI " + i.no() + ".");
                }
            }
        }
        return new int[] {paid, missed};
    }

    List<Map<String, Object>> plan(UUID owner) {
        return db.queryForList("""
            select l.loan,l.no,l.due::text as due,l.principal,l.interest,l.fee,l.paid::text as paid,l.paid is null and l.due<bank_date() as overdue
            from loan_installment l join instruction i on i.id=l.loan where i.owner=? order by l.loan,l.no
            """, owner);
    }
}
