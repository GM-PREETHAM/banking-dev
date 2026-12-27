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
    private static final Set<String> OPERATIONS = Set.of("Deposit", "Withdrawal", "Transfer", "FD", "RD");
    private static final BigDecimal MAXIMUM = BigDecimal.valueOf(1000000);
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Identity auth;
    private final Limits limits;
    private final Notices notices;
    private final DemoMode demo;
    private final Visitors visitors;
    private final Pins pins;

    Payments(JdbcTemplate db, Ledger ledger, Identity auth, Limits limits, Notices notices, DemoMode demo,
            Visitors visitors, Pins pins) {
        this.db = db;
        this.ledger = ledger;
        this.auth = auth;
        this.limits = limits;
        this.notices = notices;
        this.demo = demo;
        this.visitors = visitors;
        this.pins = pins;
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
        BigDecimal amount = amount(c.amount(), MAXIMUM);
        boolean transfer = action.equals("Transfer");
        boolean deposit = Set.of("FD", "RD").contains(action);

        if (transfer || action.equals("Withdrawal")) {
            if (!authorised(owner, c, false)) return false;
            check(ledger.available(c.source()).compareTo(amount) >= 0, "Insufficient available funds.");
        }
        if (transfer) {
            transfer(owner, c.key(), c.source(), c.target(), amount, null, c.note());
            return true;
        }
        if (action.equals("Withdrawal")) {
            String problem = limits.problem(owner, action, null, amount);
            check(problem == null, problem);
        }
        db.update("""
            insert into instruction(id,owner,operation,source,amount,state,due,paid,rate)
            values(?,?,?,?,?,?,case when ? then bank_date()+90 end,?,?)
            """, c.key(), owner, action, c.source(), amount, deposit ? "approved" : "pending", deposit, deposit ? 1 : 0,
            Interest.RATES.getOrDefault(action, BigDecimal.ZERO));
        if (deposit) ledger.post(c.key(), action, c.source(), action, amount);
        raiseAlerts(owner, c, amount);
        return true;
    }

    /** Sends an authorised transfer to another account here. Large ones to other people wait for a staff member. */
    void transfer(UUID owner, UUID key, String source, String target, BigDecimal amount, String channel, String note) {
        checkNote(note);
        check(ledger.available(source).compareTo(amount) >= 0, "Insufficient available funds.");
        check(!source.equals(target) && ledger.isActive(target), "Enter another active account.");
        String problem = limits.problem(owner, "Transfer", target, amount);
        check(problem == null, problem);
        boolean immediate = ledger.owns(owner, target) || amount.compareTo(Limits.APPROVAL_FROM) < 0;
        db.update("insert into instruction(id,owner,operation,source,target,amount,state,channel,note) values(?,?,'Transfer',?,?,?,?,?,nullif(?,''))",
            key, owner, source, target, amount, immediate ? "approved" : "pending", channel, note);
        if (immediate) {
            ledger.post(key, "Transfer", source, target, amount);
            announceTransfer(owner, target, amount);
        }
        raiseAlerts(owner, "Transfer", key, amount);
    }

    static void checkNote(String note) {
        check(note.length() <= 80 && note.chars().noneMatch(Character::isISOControl), "Use a note of up to 80 characters.");
    }

    /**
     * Whether the customer proved this payment is theirs. Visitors have a PIN and no authenticator.
     * Everyone else uses the PIN for quick payments and an authenticator code for the rest.
     */
    boolean authorised(UUID owner, BankCommand c, boolean quick) throws Exception {
        if (demo.shared(owner)) return true;
        if (!quick && !visitors.managed(owner)) return codeAccepted(owner, c.code());
        check(pins.isSet(owner), "Set up your pay ID and PIN first.");
        return pins.accepted(owner, c.pin());
    }

    boolean codeAccepted(UUID owner, String code) throws Exception {
        if (demo.shared(owner)) return true; // Visitors to the public demo have no authenticator
        return !auth.limited() && !auth.blocked(owner) && auth.fresh(owner, code);
    }

    void announceTransfer(UUID owner, String target, BigDecimal amount) {
        if (!ledger.owns(owner, target))
            notices.tellAccountOwner(target, "You received " + Ledger.money(amount) + " from "
                + db.queryForObject("select display_name from customer where id=?", String.class, owner) + ".");
    }

    static BigDecimal amount(String text) {
        return amount(text, MAXIMUM);
    }

    static BigDecimal amount(String text, BigDecimal most) {
        check(text.matches("[0-9]{1,8}([.][0-9]{1,2})?"), "Use a positive INR amount with up to two decimal places.");
        BigDecimal amount = new BigDecimal(text);
        check(amount.signum() > 0 && amount.compareTo(most) <= 0, "Enter ₹0.01 to " + Ledger.money(most) + ".");
        return amount;
    }

    void raiseAlerts(UUID owner, BankCommand c, BigDecimal amount) {
        raiseAlerts(owner, c.action(), c.key(), amount);
    }

    private void raiseAlerts(UUID owner, String action, UUID key, BigDecimal amount) {
        if (amount.compareTo(Limits.APPROVAL_FROM) >= 0) auth.alert(owner, "High value " + action + " · " + key);
        int recent = db.queryForObject("""
            select count(*) from instruction where owner=? and created>now()-interval '5 minutes'
            and schedule is null and operation not in ('Interest','Reversal')
            """, Integer.class, owner);
        if (recent == 3) auth.alert(owner, "Multiple requests in five minutes");
    }
}
