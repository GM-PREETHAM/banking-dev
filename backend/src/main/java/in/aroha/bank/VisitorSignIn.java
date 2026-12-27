package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Online sign-in without a password. A visitor opens a private account with a name and PIN, or looks at the shared samples.
 * This address does not exist on a local copy.
 */
@RestController
@ConditionalOnProperty(name = "aroha.demo", havingValue = "true")
class VisitorSignIn {
    static final BigDecimal OPENING = BigDecimal.valueOf(100000);
    private static final int CUSTOMERS = 1500;
    private final Identity identity;
    private final DemoMode mode;
    private final Visitors visitors;
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Pins pins;
    private final Notices notices;
    private final Limiter limiter;

    VisitorSignIn(Identity identity, DemoMode mode, Visitors visitors, JdbcTemplate db, Ledger ledger, Pins pins, Notices notices, Limiter limiter) {
        this.identity = identity;
        this.mode = mode;
        this.visitors = visitors;
        this.db = db;
        this.ledger = ledger;
        this.pins = pins;
        this.notices = notices;
        this.limiter = limiter;
    }

    record Choice(String role, String name, String pin) {}

    @ExceptionHandler(Invalid.class)
    Map<String, String> invalid(Invalid e) {
        return Map.of("error", e.getMessage());
    }

    @PostMapping("/api/demo")
    @Transactional(rollbackFor = Exception.class)
    public Map<String, String> enter(@RequestBody Choice choice, Principal user, HttpServletRequest req, HttpServletResponse res) throws Exception {
        String role = Objects.toString(choice.role(), "");
        UUID current = user == null ? null : UUID.fromString(user.getName());
        check(role.equals("OPEN") || DemoMode.SHARED.containsKey(role), "Choose customer, staff or admin.");
        check(current == null || visitors.managed(current), "Sign out of your own account first.");
        check(!identity.limited(), "Too many attempts. Wait a minute and try again.");
        UUID tenant = current == null ? null : visitors.tenant(current);
        UUID id;
        if (role.equals("OPEN")) {
            check(tenant == null, "You already have an account open.");
            check(limiter.allow("open", 5), "Too many new accounts. Wait a minute and try again.");
            id = open(Objects.toString(choice.name(), "").strip(), choice.pin());
            role = "CUSTOMER";
        } else {
            id = tenant == null ? DemoMode.SHARED.get(role) : role.equals("CUSTOMER") ? tenant : worker(tenant, role);
        }
        identity.enter(id, role, Identity.browser(req), req, res);
        return Map.of("ok", "true");
    }

    private UUID open(String name, String pin) throws Exception {
        check(name.matches("[\\p{L}\\p{M}][\\p{L}\\p{M} .'-]{1,39}"), "Enter a name of 2 to 40 letters.");
        Pins.checkStrength(pin);
        ledger.lock();
        check(db.queryForObject("select count(*) from customer where tenant=id", Integer.class) < CUSTOMERS, "No more accounts can be opened today. Try again tomorrow.");
        UUID id = UUID.randomUUID();
        String first = java.text.Normalizer.normalize(name.split(" ")[0], java.text.Normalizer.Form.NFD).toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z]", "");
        if (first.length() < 2) first = "user";
        if (first.length() > 20) first = first.substring(0, 20);
        String payId;
        do payId = first + java.util.concurrent.ThreadLocalRandom.current().nextInt(100, 10000);
        while (ledger.exists("select 1 from customer where pay_id=?", payId));

        db.update("insert into customer(id,display_name,kyc_status,pay_id) values(?,?,'verified',?)", id, name, payId);
        db.update("update customer set tenant=id where id=?", id);
        signIn(id, "CUSTOMER");
        pins.set(id, pin);
        String savings = null;
        for (String kind : new String[] {"Savings", "Current"}) {
            String number = db.queryForObject("""
                insert into account(branch_id,customer_id,account_number,kind,status)
                select id,?,nextval('demo_number')::text,?,'active' from branch where code='BLR01' returning account_number
                """, String.class, id, kind);
            if (savings == null) savings = number;
        }
        UUID deposit = UUID.randomUUID();
        db.update("insert into instruction(id,owner,operation,source,amount,state) values(?,?,'Deposit',?,?,'approved')", deposit, id, savings, OPENING);
        ledger.post(deposit, "Opening balance", "Cash", savings, OPENING);
        notices.tell(id, "Welcome, " + name + ". Your pay ID is " + payId + "@aroha.");
        return id;
    }

    /** The staff or admin sign-in that can only see this visitor's own accounts. */
    private UUID worker(UUID tenant, String role) {
        UUID id = UUID.nameUUIDFromBytes((tenant + role).getBytes(StandardCharsets.UTF_8));
        ledger.lock();
        if (!ledger.exists("select 1 from customer where id=?", id)) {
            db.update("insert into customer(id,display_name,tenant) values(?,?,?)", id, role.equals("STAFF") ? "Branch staff" : "Bank administrator", tenant);
            signIn(id, role);
        }
        return id;
    }

    /** No password matches '!', and a blank authenticator cannot sign in. */
    private void signIn(UUID id, String role) {
        db.update("insert into identity_login(customer_id,login,password_hash,otp_secret,last_step,role) values(?,?,'!','',0,?)",
            id, role.toLowerCase() + "-" + id.toString().substring(0, 13), role);
    }
}
