package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Saved transfer recipients. Transfers to a payee still need a fresh authenticator code. */
@Component
class Payees {
    private static final int LIMIT = 20;
    private final JdbcTemplate db;
    private final Ledger ledger;

    Payees(JdbcTemplate db, Ledger ledger) {
        this.db = db;
        this.ledger = ledger;
    }

    List<Map<String, Object>> of(UUID owner) {
        return db.queryForList("select id,nickname,account_number,added<bank_date() as trusted from payee where owner=? order by lower(nickname),created", owner);
    }

    void save(UUID owner, BankCommand c) {
        check(c.name().matches("[\\p{L}\\p{M}\\p{N} .'-]{2,40}"), "Use a payee name of 2 to 40 letters or numbers.");
        check(ledger.isActive(c.target()), "Enter another active demo account.");
        check(!ledger.exists("select 1 from account where customer_id=? and account_number=?", owner, c.target()), "This is your own account.");
        check(!ledger.exists("select 1 from payee where owner=? and account_number=?", owner, c.target()), "This account is already saved.");
        check(of(owner).size() < LIMIT, "You can save up to 20 payees.");
        db.update("insert into payee(owner,nickname,account_number) values(?,?,?)", owner, c.name(), c.target());
    }

    void remove(UUID owner, BankCommand c) {
        check(db.update("delete from payee where id=? and owner=?", c.ref(), owner) == 1, "Payee is unavailable.");
    }
}
