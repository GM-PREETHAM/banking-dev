package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Banking API. Checks who is asking, then hands each command to the class that owns its rules. */
@RestController
@RequestMapping("/api/bank")
class Bank {
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Identity auth;
    private final BankView view;
    private final StaffDesk staffDesk;
    private final Payments payments;
    private final Products products;
    private final Payees payees;

    Bank(JdbcTemplate db, Ledger ledger, Identity auth, BankView view, StaffDesk staffDesk,
            Payments payments, Products products, Payees payees) {
        this.db = db;
        this.ledger = ledger;
        this.auth = auth;
        this.view = view;
        this.staffDesk = staffDesk;
        this.payments = payments;
        this.products = products;
        this.payees = payees;
    }

    @ExceptionHandler(Invalid.class)
    Map<String, String> invalid(Invalid e) {
        return Map.of("error", e.getMessage());
    }

    @GetMapping
    Map<String, Object> view(Principal user) {
        UUID id = UUID.fromString(user.getName());
        return switch (role(id)) {
            case "CUSTOMER" -> view.customer(id);
            case "STAFF" -> view.staff(id);
            case "ADMIN" -> view.admin();
            default -> throw new Invalid("Administrator access required.");
        };
    }

    @PostMapping
    @Transactional(rollbackFor = Exception.class)
    Map<String, String> command(Principal user, @RequestBody BankCommand c) throws Exception {
        UUID id = UUID.fromString(user.getName());
        check(c.key() != null, "Missing request ID.");
        // One change at a time in this single-branch sandbox, so balance checks cannot race.
        db.execute("select pg_advisory_xact_lock(782419)");
        check(!ledger.exists("select 1 from bank_command where id=?", c.key()), "Already processed. Refresh to see the result.");

        if (role(id).equals("STAFF")) staffDesk.handle(id, c);
        else if (!customerCommand(id, c))
            return Map.of("error", "Use a fresh authenticator code or wait for the attempt limit to reset.");

        db.update("insert into bank_command(id,actor,action) values(?,?,?)", c.key(), id, c.action());
        auth.audit(id, "Banking · " + c.action());
        return Map.of("ok", "true");
    }

    /** Returns false only when an authenticator code is refused. */
    private boolean customerCommand(UUID id, BankCommand c) throws Exception {
        check(role(id).equals("CUSTOMER") && ledger.exists("select 1 from customer where id=? and kyc_status='verified'", id),
            "Complete customer verification first.");
        switch (c.action()) {
            case "Open" -> payments.open(id, c.target());
            case "Save payee" -> payees.save(id, c);
            case "Remove payee" -> payees.remove(id, c);
            default -> {
                check(ledger.exists("select 1 from account where customer_id=? and account_number=? and status='active'", id, c.source()),
                    "Select your active account.");
                switch (c.action()) {
                    case "Repay", "Collect", "Installment" -> products.service(id, c);
                    default -> { return payments.request(id, c); }
                }
            }
        }
        return true;
    }

    private String role(UUID id) {
        return db.queryForObject("select role from identity_login where customer_id=?", String.class, id);
    }
}
