package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Keeps each online visitor's accounts private. Staff and administrators only see and change customers in their own tenant.
 * On a local copy nobody has a tenant, so everyone belongs to the same branch.
 */
@Component
class Visitors {
    private final JdbcTemplate db;
    private final DemoMode mode;

    Visitors(JdbcTemplate db, DemoMode mode) {
        this.db = db;
        this.mode = mode;
    }

    UUID tenant(UUID id) {
        return db.queryForObject("select tenant from customer where id=?", UUID.class, id);
    }

    /** Sign-ins without a password or authenticator: the shared samples and visitors' own accounts. */
    boolean managed(UUID id) {
        return mode.shared(id) || mode.online() && tenant(id) != null;
    }

    boolean sameTenant(UUID a, UUID b) {
        return Objects.equals(tenant(a), tenant(b));
    }

    UUID ownerOf(String account) {
        var owners = db.queryForList("select customer_id from account where account_number=?", UUID.class, account);
        return owners.isEmpty() ? null : owners.getFirst();
    }

    /** Refuses staff work on a customer who belongs to someone else. */
    void checkReach(UUID worker, String account, UUID instruction) {
        if (!account.isEmpty()) {
            UUID owner = ownerOf(account);
            check(owner != null && sameTenant(worker, owner), "Refresh the account list.");
        }
        if (instruction != null) {
            var owners = db.queryForList("select owner from instruction where id=?", UUID.class, instruction);
            check(!owners.isEmpty() && sameTenant(worker, owners.getFirst()), "Request already reviewed or unavailable.");
        }
    }
}
