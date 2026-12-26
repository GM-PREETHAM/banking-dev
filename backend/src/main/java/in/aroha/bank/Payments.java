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
    private static final BigDecimal HIGH_VALUE = BigDecimal.valueOf(50000);
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Identity auth;

    Payments(JdbcTemplate db, Ledger ledger, Identity auth) {
        this.db = db;
        this.ledger = ledger;
        this.auth = auth;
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
        boolean immediate = transfer || deposit;

        if (transfer || action.equals("Withdrawal")) {
            if (auth.limited() || auth.blocked(owner) || !auth.fresh(owner, c.code())) return false;
            check(ledger.balance(c.source()).compareTo(amount) >= 0, "Insufficient funds.");
        }
        if (transfer) check(!c.source().equals(c.target()) && ledger.isActive(c.target()), "Enter another active demo account.");

        db.update("""
            insert into instruction(id,owner,operation,source,target,amount,state,due,paid,rate)
            values(?,?,?,?,?,?,?,case when ? then current_date+90 end,?,?)
            """, c.key(), owner, action, c.source(), transfer ? c.target() : null, amount,
            immediate ? "approved" : "pending", deposit, deposit ? 1 : 0, Interest.RATES.getOrDefault(action, BigDecimal.ZERO));
        if (immediate) ledger.post(c.key(), action, c.source(), transfer ? c.target() : action, amount);
        raiseAlerts(owner, c, amount);
        return true;
    }

    private static BigDecimal amount(String text) {
        check(text.matches("[0-9]{1,7}([.][0-9]{1,2})?"), "Use a positive INR amount with up to two decimal places.");
        BigDecimal amount = new BigDecimal(text);
        check(amount.signum() > 0 && amount.compareTo(MAXIMUM) <= 0, "Enter ₹0.01 to ₹10,00,000.");
        return amount;
    }

    private void raiseAlerts(UUID owner, BankCommand c, BigDecimal amount) {
        if (amount.compareTo(HIGH_VALUE) >= 0) auth.alert(owner, "High value " + c.action() + " · " + c.key());
        int recent = db.queryForObject("select count(*) from instruction where owner=? and created>now()-interval '5 minutes'", Integer.class, owner);
        if (recent == 3) auth.alert(owner, "Multiple requests in five minutes");
    }
}
