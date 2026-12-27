package in.aroha.bank;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Fraud limits on money leaving a customer. Moves between a customer's own accounts are exempt. */
@Component
class Limits {
    static final BigDecimal APPROVAL_FROM = BigDecimal.valueOf(50000);
    static final BigDecimal DAILY_TRANSFERS = BigDecimal.valueOf(200000);
    static final BigDecimal DAILY_WITHDRAWALS = BigDecimal.valueOf(100000);
    static final BigDecimal NEW_PAYEE = BigDecimal.valueOf(10000);
    private final JdbcTemplate db;
    private final Ledger ledger;

    Limits(JdbcTemplate db, Ledger ledger) {
        this.db = db;
        this.ledger = ledger;
    }

    /** Returns why the payment is not allowed today, or null when it is. */
    String problem(UUID owner, String operation, String target, BigDecimal amount) {
        boolean transfer = operation.equals("Transfer");
        if (transfer && ledger.owns(owner, target)) return null;
        BigDecimal limit = transfer ? DAILY_TRANSFERS : DAILY_WITHDRAWALS; // Bills use the withdrawal limit
        if (usedToday(owner, operation, null).add(amount).compareTo(limit) > 0)
            return "This is over your daily " + operation.toLowerCase() + " limit of " + Ledger.money(limit) + ".";
        if (transfer && !isTrustedPayee(owner, target) && usedToday(owner, operation, target).add(amount).compareTo(NEW_PAYEE) > 0)
            return "New recipients can receive up to " + Ledger.money(NEW_PAYEE)
                + " a day. Save the payee, then send more from the next business day.";
        return null;
    }

    /** A payee becomes trusted on the business day after it is saved. */
    boolean isTrustedPayee(UUID owner, String target) {
        return ledger.exists("select 1 from payee where owner=? and account_number=? and added<bank_date()", owner, target);
    }

    private BigDecimal usedToday(UUID owner, String operation, String target) {
        return db.queryForObject("""
            select coalesce(sum(amount),0) from instruction i
            where owner=? and operation=? and booked=bank_date() and state<>'declined' and (?::text is null or target=?)
            and not exists(select 1 from account a where a.customer_id=i.owner and a.account_number=i.target)
            """, BigDecimal.class, owner, operation, target, target);
    }
}
