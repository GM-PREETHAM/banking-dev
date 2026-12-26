package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** The append-only, double-entry journal. Balances are always calculated from it. */
@Component
class Ledger {
    private final JdbcTemplate db;

    Ledger(JdbcTemplate db) {
        this.db = db;
    }

    BigDecimal balance(String account) {
        return db.queryForObject("select coalesce(sum(delta),0) from posting where ledger=?", BigDecimal.class, account);
    }

    /** Moves money from the debit ledger to the credit ledger. Customer accounts cannot go below zero. */
    void post(UUID ref, String memo, String debit, String credit, BigDecimal amount) {
        boolean customerAccount = debit.matches("[0-9]+");
        if (customerAccount) check(balance(debit).compareTo(amount) >= 0, "Insufficient funds.");
        db.update("insert into journal(ref,memo,debit,credit,amount) values(?,?,?,?,?)", ref, memo, debit, credit, amount);
    }

    boolean exists(String sql, Object... args) {
        return Boolean.TRUE.equals(db.queryForObject("select exists(" + sql + ")", Boolean.class, args));
    }

    boolean isActive(String account) {
        return exists("select 1 from account where account_number=? and status='active'", account);
    }
}
