package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Customer requests: opening accounts, cash, transfers and new products. */
@Component
class Payments {
    private static final Set<String> OPERATIONS = Set.of("Deposit", "Withdrawal", "Transfer", "Loan", "FD", "RD");
    private static final BigDecimal MAXIMUM = BigDecimal.valueOf(1000000);
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Identity auth;
    private final Limits limits;
    private final Notices notices;
    private final DemoMode demo;

    Payments(JdbcTemplate db, Ledger ledger, Identity auth, Limits limits, Notices notices, DemoMode demo) {
        this.db = db;
        this.ledger = ledger;
        this.auth = auth;
        this.limits = limits;
        this.notices = notices;
        this.demo = demo;
    }

    void open(UUID owner, String kind) {
        check(Set.of("Savings", "Current").contains(kind), "Select an account type.");
        check(!ledger.exists("select 1 from account where customer_id=? and kind=? and status<>'closed'", owner, kind),
            "You already have this account type.");
        db.update("""
            insert into account(branch_id,customer_id,account_number,kind)
            select id,?,nextval('demo_number')::text,? from branch where code='BLR01'
            """, owner, kind);
    }

    /** Returns false when the authenticator code is refused. That must not roll back, so the failed attempt stays recorded. */
    boolean request(UUID owner, BankCommand c) throws Exception {
        String action = c.action();
        check(OPERATIONS.contains(action), "Unknown operation.");
        BigDecimal amount = amount(c.amount());
        boolean transfer = action.equals("Transfer");
        boolean deposit = Set.of("FD", "RD").contains(action);
        boolean loan = action.equals("Loan");
        if (loan) Loans.checkTerms(amount, c.termNumber());

        if (transfer || action.equals("Withdrawal")) {
            if (!codeAccepted(owner, c.code())) return false;
            check(ledger.available(c.source()).compareTo(amount) >= 0, "Insufficient available funds.");
        }
        if (transfer) check(!c.source().equals(c.target()) && ledger.isActive(c.target()), "Enter another active demo account.");
        if (transfer || action.equals("Withdrawal")) {
            String problem = limits.problem(owner, action, c.target(), amount);
            check(problem == null, problem);
        }
        // Large transfers to other people wait for a staff member to approve them.
        boolean immediate = deposit || transfer && (ledger.owns(owner, c.target()) || amount.compareTo(Limits.APPROVAL_FROM) < 0);

        db.update("""
            insert into instruction(id,owner,operation,source,target,amount,state,due,paid,rate,term)
            values(?,?,?,?,?,?,?,case when ? then bank_date()+90 end,?,?,?)
            """, c.key(), owner, action, c.source(), transfer ? c.target() : null, amount,
            immediate ? "approved" : "pending", deposit, deposit ? 1 : 0,
            Interest.RATES.getOrDefault(action, BigDecimal.ZERO), loan ? c.termNumber() : null);
        if (immediate) ledger.post(c.key(), action, c.source(), transfer ? c.target() : action, amount);
        if (immediate && transfer) announceTransfer(owner, c.source(), c.target(), amount);
        raiseAlerts(owner, c, amount);
        return true;
    }

    boolean codeAccepted(UUID owner, String code) throws Exception {
        if (demo.shared(owner)) return true; // Visitors to the public demo have no authenticator
        return !auth.limited() && !auth.blocked(owner) && auth.fresh(owner, code);
    }

    void announceTransfer(UUID owner, String source, String target, BigDecimal amount) {
        if (!ledger.owns(owner, target))
            notices.tellAccountOwner(target, "You received " + Ledger.money(amount) + " from account " + source + ".");
    }

    static BigDecimal amount(String text) {
        check(text.matches("[0-9]{1,7}([.][0-9]{1,2})?"), "Use a positive INR amount with up to two decimal places.");
        BigDecimal amount = new BigDecimal(text);
        check(amount.signum() > 0 && amount.compareTo(MAXIMUM) <= 0, "Enter ₹0.01 to ₹10,00,000.");
        return amount;
    }

    private void raiseAlerts(UUID owner, BankCommand c, BigDecimal amount) {
        if (amount.compareTo(Limits.APPROVAL_FROM) >= 0) auth.alert(owner, "High value " + c.action() + " · " + c.key());
        int recent = db.queryForObject("""
            select count(*) from instruction where owner=? and created>now()-interval '5 minutes'
            and schedule is null and operation not in ('Interest','Reversal')
            """, Integer.class, owner);
        if (recent == 3) auth.alert(owner, "Multiple requests in five minutes");
    }
}
