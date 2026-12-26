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
    private final Schedules schedules;
    private final Reversals reversals;
    private final EndOfDay endOfDay;
    private final Notices notices;
    private final DemoMode demo;
    private final Limiter limiter;

    Bank(JdbcTemplate db, Ledger ledger, Identity auth, BankView view, StaffDesk staffDesk,
            Payments payments, Products products, Payees payees, Schedules schedules,
            Reversals reversals, EndOfDay endOfDay, Notices notices, DemoMode demo, Limiter limiter) {
        this.db = db;
        this.ledger = ledger;
        this.auth = auth;
        this.view = view;
        this.staffDesk = staffDesk;
        this.payments = payments;
        this.products = products;
        this.payees = payees;
        this.schedules = schedules;
        this.reversals = reversals;
        this.endOfDay = endOfDay;
        this.notices = notices;
        this.demo = demo;
        this.limiter = limiter;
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
        check(!demo.online() || limiter.allow("command", 40), "Too many requests. Wait a minute and try again.");
        ledger.lock();
        check(!ledger.exists("select 1 from bank_command where id=?", c.key()), "Already processed. Refresh to see the result.");

        boolean accepted = true;
        switch (role(id)) {
            case "STAFF" -> staffDesk.handle(id, c);
            case "ADMIN" -> adminCommand(id, c);
            default -> accepted = customerCommand(id, c);
        }
        if (!accepted) return Map.of("error", "Use a fresh authenticator code or wait for the attempt limit to reset.");

        db.update("insert into bank_command(id,actor,action) values(?,?,?)", c.key(), id, c.action());
        auth.audit(id, "Banking · " + c.action());
        return Map.of("ok", "true");
    }

    @PostMapping("/seen")
    Map<String, String> seen(Principal user) {
        notices.markSeen(UUID.fromString(user.getName()));
        return Map.of("ok", "true");
    }

    private void adminCommand(UUID id, BankCommand c) {
        switch (c.action()) {
            case "End of day" -> endOfDay.run(id, c.termNumber());
            case "Approve reversal" -> reversals.decide(id, c.ref(), true);
            case "Decline reversal" -> reversals.decide(id, c.ref(), false);
            default -> throw new Invalid("Invalid administrator action.");
        }
    }

    /** Returns false only when an authenticator code is refused. */
    private boolean customerCommand(UUID id, BankCommand c) throws Exception {
        check(role(id).equals("CUSTOMER") && ledger.exists("select 1 from customer where id=? and kyc_status='verified'", id),
            "Complete customer verification first.");
        switch (c.action()) {
            case "Open" -> payments.open(id, c.target());
            case "Save payee" -> payees.save(id, c);
            case "Remove payee" -> payees.remove(id, c);
            case "Cancel schedule" -> schedules.cancel(id, c.ref());
            default -> {
                check(ledger.exists("select 1 from account where customer_id=? and account_number=? and status='active'", id, c.source()),
                    "Select your active account.");
                switch (c.action()) {
                    case "Repay", "Pay EMI", "Collect", "Installment" -> products.service(id, c);
                    case "Schedule payment" -> { return schedules.create(id, c); }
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
