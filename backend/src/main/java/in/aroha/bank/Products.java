package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Paying loan and RD installments, repaying loans and collecting matured deposits. */
@Component
class Products {
    private static final String OPEN = """
        select *, due<=bank_date() as ready, bank_date()>=due-90+paid*30 as payable, bank_date()-(due-90) as held
        from instruction where state='approved' and due is not null
        """;
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Loans loans;
    private final Notices notices;

    Products(JdbcTemplate db, Ledger ledger, Loans loans, Notices notices) {
        this.db = db;
        this.ledger = ledger;
        this.loans = loans;
        this.notices = notices;
    }

    void service(UUID owner, BankCommand c) {
        var rows = db.queryForList(OPEN + " and id=? and source=? and owner=?", c.ref(), c.source(), owner);
        check(!rows.isEmpty(), "Product is unavailable.");
        var product = rows.getFirst();
        switch (c.action()) {
            case "Installment" -> payInstallment(product);
            case "Pay EMI" -> {
                check(product.get("operation").equals("Loan"), "Select a loan.");
                loans.payNext(id(product), source(product));
            }
            case "Repay" -> repay(product);
            default -> collect(product);
        }
    }

    private void payInstallment(Map<String, Object> p) {
        check(p.get("operation").equals("RD") && (Integer) p.get("paid") < Interest.RD_INSTALLMENTS && (Boolean) p.get("payable"),
            "Installment not yet due.");
        ledger.post(id(p), "RD installment", source(p), "RD", amount(p));
        db.update("update instruction set paid=paid+1 where id=?", id(p));
    }

    private void repay(Map<String, Object> p) {
        check(p.get("operation").equals("Loan"), "Select a loan.");
        if (p.get("term") != null) {
            loans.closeEarly(id(p), source(p));
            return;
        }
        ledger.post(id(p), "Loan repayment", source(p), "Loans", amount(p));
        BigDecimal interest = interest(p);
        if (interest.signum() > 0) ledger.post(id(p), "Loan interest", source(p), "Interest income", interest);
        settle(p);
    }

    private void collect(Map<String, Object> p) {
        String operation = (String) p.get("operation");
        int paid = (Integer) p.get("paid");
        check(!operation.equals("Loan") && (Boolean) p.get("ready") && paid == (operation.equals("RD") ? Interest.RD_INSTALLMENTS : 1),
            "Deposit not ready.");
        ledger.post(id(p), "Maturity", operation, source(p), amount(p).multiply(BigDecimal.valueOf(paid)));
        BigDecimal interest = interest(p);
        if (interest.signum() > 0) ledger.post(id(p), "Interest earned", "Interest expense", source(p), interest);
        settle(p);
    }

    /** Collects RD installments that are due. Money is tried again each day until it is available. */
    int collectInstallments() {
        int collected = 0;
        for (var p : db.queryForList(OPEN + " and operation='RD' and paid<3 and bank_date()>=due-90+paid*30 order by id")) {
            if (!ledger.canPay(source(p), amount(p))) continue;
            payInstallment(p);
            notices.tell((UUID) p.get("owner"), "Recurring deposit installment of " + Ledger.money(amount(p)) + " was paid from account " + source(p) + ".");
            collected++;
        }
        return collected;
    }

    /** Pays matured deposits and their interest into the customer's account. */
    int payMatured() {
        var ready = db.queryForList(OPEN + " and due<=bank_date() and (operation='FD' or operation='RD' and paid=3) order by id");
        for (var p : ready) {
            collect(p);
            notices.tell((UUID) p.get("owner"), "Your " + (p.get("operation").equals("FD") ? "fixed" : "recurring") + " deposit matured. "
                + Ledger.money(amount(p).multiply(BigDecimal.valueOf((Integer) p.get("paid"))).add(interest(p))) + " was paid into account " + source(p) + ".");
        }
        return ready.size();
    }

    private void settle(Map<String, Object> p) {
        db.update("update instruction set state='settled' where id=?", id(p));
    }

    /** Interest on a product row that includes its rate and days held. Loans with EMIs use their repayment plan instead. */
    static BigDecimal interest(Map<String, Object> p) {
        if (p.get("term") != null) return BigDecimal.ZERO;
        int held = p.get("held") == null ? 0 : ((Number) p.get("held")).intValue();
        return Interest.on((String) p.get("operation"), amount(p), (BigDecimal) p.get("rate"), held);
    }

    private static UUID id(Map<String, Object> p) { return (UUID) p.get("id"); }
    private static String source(Map<String, Object> p) { return (String) p.get("source"); }
    private static BigDecimal amount(Map<String, Object> p) { return (BigDecimal) p.get("amount"); }
}
