package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Transfers to accounts at other banks. IMPS and RTGS settle at once, and NEFT settles in a batch at end of day.
 * No real network is connected. Account numbers ending in 0000 act as accounts the other bank cannot find.
 */
@Component
class BankTransfers {
    record Mode(BigDecimal least, BigDecimal most) {}

    static final Map<String, Mode> MODES = Map.of(
        "IMPS", new Mode(BigDecimal.ONE, BigDecimal.valueOf(500000)),
        "NEFT", new Mode(BigDecimal.ONE, BigDecimal.valueOf(1000000)),
        "RTGS", new Mode(BigDecimal.valueOf(200000), BigDecimal.valueOf(2500000)));
    static final BigDecimal DAILY = BigDecimal.valueOf(2500000);
    private static final String OPERATION = "Bank transfer", OUT = "Other banks", CLEARING = "NEFT clearing";
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Notices notices;
    private final Payments payments;

    BankTransfers(JdbcTemplate db, Ledger ledger, Notices notices, Payments payments) {
        this.db = db;
        this.ledger = ledger;
        this.notices = notices;
        this.payments = payments;
    }

    void save(UUID owner, BankCommand c) {
        check(c.name().matches("[\\p{L}\\p{M}\\p{N} .'-]{2,40}"), "Use a name of 2 to 40 letters or numbers.");
        check(c.ifsc().matches("[A-Z]{4}0[A-Z0-9]{6}"), "Enter an 11-character IFSC, such as ABCD0123456.");
        check(c.target().matches("[0-9]{9,18}"), "Enter an account number of 9 to 18 digits.");
        check(!ledger.exists("select 1 from beneficiary where owner=? and ifsc=? and number=?", owner, c.ifsc(), c.target()), "This account is already saved.");
        check(of(owner).size() < 20, "You can save up to 20 accounts.");
        db.update("insert into beneficiary(id,owner,name,ifsc,number) values(?,?,?,?,?)", c.key(), owner, c.name(), c.ifsc(), c.target());
    }

    void remove(UUID owner, UUID ref) {
        check(db.update("delete from beneficiary where id=? and owner=?", ref, owner) == 1, "This account is unavailable.");
    }

    List<Map<String, Object>> of(UUID owner) {
        return db.queryForList("select id,name,ifsc,number,added<bank_date() as trusted from beneficiary where owner=? order by lower(name)", owner);
    }

    boolean send(UUID owner, BankCommand c) throws Exception {
        Mode mode = MODES.get(c.mode());
        check(mode != null, "Choose IMPS, NEFT or RTGS.");
        BigDecimal amount = Payments.amount(c.amount(), mode.most());
        check(amount.compareTo(mode.least()) >= 0, c.mode() + " starts at " + Ledger.money(mode.least()) + ".");
        Payments.checkNote(c.note());
        var rows = db.queryForList("select *,added<bank_date() as trusted from beneficiary where id=? and owner=?", c.ref(), owner);
        check(!rows.isEmpty(), "Choose a saved account.");
        var to = rows.getFirst();
        if (!payments.authorised(owner, c, false)) return false;
        check(ledger.available(c.source()).compareTo(amount) >= 0, "Insufficient available funds.");
        BigDecimal used = db.queryForObject("""
            select coalesce(sum(amount),0) from instruction where owner=? and operation=? and booked=bank_date() and state not in ('declined','returned')
            """, BigDecimal.class, owner, OPERATION);
        check(used.add(amount).compareTo(DAILY) <= 0, "This is over your daily limit of " + Ledger.money(DAILY) + " to other banks.");

        // Large payments, and larger first payments to a new account, are checked by staff.
        boolean review = amount.compareTo(Limits.APPROVAL_FROM) >= 0 || !(Boolean) to.get("trusted") && amount.compareTo(Limits.NEW_PAYEE) > 0;
        String target = to.get("name") + " · " + to.get("ifsc") + " · " + to.get("number");
        db.update("insert into instruction(id,owner,operation,source,target,amount,state,channel,note) values(?,?,?,?,?,?,?,?,nullif(?,''))",
            c.key(), owner, OPERATION, c.source(), target, amount, review ? "pending" : "approved", c.mode(), c.note());
        if (!review) release(c.key());
        payments.raiseAlerts(owner, c, amount);
        return true;
    }

    /** Sends an approved transfer out. The caller has already moved it to the approved state. */
    void release(UUID ref) {
        var t = db.queryForMap("select * from instruction where id=?", ref);
        String source = (String) t.get("source");
        BigDecimal amount = (BigDecimal) t.get("amount");
        if ("NEFT".equals(t.get("channel"))) {
            ledger.post(ref, "NEFT transfer", source, CLEARING, amount);
            return;
        }
        ledger.post(ref, t.get("channel") + " transfer", source, OUT, amount);
        finish(t, OUT);
    }

    /** Settles the day's NEFT batch. Returns how many payments were handled. */
    int settle() {
        var batch = db.queryForList("select * from instruction where operation=? and channel='NEFT' and state='approved' and paid=0 order by serial", OPERATION);
        for (var t : batch) finish(t, CLEARING);
        return batch.size();
    }

    /** Completes a transfer, or puts the money back when the other bank has no such account. */
    private void finish(Map<String, Object> t, String holding) {
        UUID ref = (UUID) t.get("id"), owner = (UUID) t.get("owner");
        BigDecimal amount = (BigDecimal) t.get("amount");
        String what = "Your " + t.get("channel") + " transfer of " + Ledger.money(amount);
        if (((String) t.get("target")).endsWith("0000")) {
            ledger.post(ref, "Returned payment", holding, (String) t.get("source"), amount);
            db.update("update instruction set state='returned' where id=?", ref);
            notices.tell(owner, what + " was returned. The other bank could not find that account.");
            return;
        }
        if (holding.equals(CLEARING)) ledger.post(ref, "NEFT settlement", CLEARING, OUT, amount);
        db.update("update instruction set paid=1 where id=?", ref);
        notices.tell(owner, what + " was completed.");
    }
}
