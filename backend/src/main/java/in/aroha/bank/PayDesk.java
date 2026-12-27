package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Paying and requesting money by pay ID, such as ravi@aroha. */
@Component
class PayDesk {
    static final BigDecimal MAXIMUM = BigDecimal.valueOf(100000);
    private static final String SUFFIX = "@aroha";
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Payments payments;
    private final Pins pins;
    private final Notices notices;
    private final Visitors visitors;

    PayDesk(JdbcTemplate db, Ledger ledger, Payments payments, Pins pins, Notices notices, Visitors visitors) {
        this.db = db;
        this.ledger = ledger;
        this.payments = payments;
        this.pins = pins;
        this.notices = notices;
        this.visitors = visitors;
    }

    record Person(UUID id, String name, String payId, String account) {}

    static String handle(String text) {
        String id = text.strip().toLowerCase(Locale.ROOT);
        return id.endsWith(SUFFIX) ? id.substring(0, id.length() - SUFFIX.length()) : id;
    }

    /** Who a pay ID belongs to. Money goes to their oldest active savings account, or a current account. */
    Person find(UUID asker, String payId) {
        var found = db.query("""
            select c.id,c.display_name,c.pay_id,(select account_number from account a where a.customer_id=c.id and a.status='active'
             order by kind desc,created_at limit 1) as account from customer c where pay_id=?
            """, (r, i) -> new Person(r.getObject("id", UUID.class), r.getString("display_name"), r.getString("pay_id") + SUFFIX, r.getString("account")), handle(payId));
        check(!found.isEmpty() && found.getFirst().account() != null, "No one uses that pay ID. Check it and try again.");
        check(!found.getFirst().id().equals(asker), "This is your own pay ID.");
        return found.getFirst();
    }

    /** Chooses a pay ID and PIN. Returns false when the authenticator code is refused. */
    boolean setUp(UUID owner, BankCommand c) throws Exception {
        check(!visitors.managed(owner), "Your pay ID is already set up.");
        String id = handle(c.target());
        check(id.matches("[a-z0-9][a-z0-9.]{2,29}"), "Use 3 to 30 letters, numbers or dots for your pay ID.");
        check(!ledger.exists("select 1 from identity_login where customer_id=? and login=?", owner, id), "Choose a pay ID that is different from your login ID.");
        check(!ledger.exists("select 1 from customer where pay_id=? and id<>?", id, owner), "That pay ID is taken. Choose another.");
        Pins.checkStrength(c.pin());
        if (!payments.codeAccepted(owner, c.code())) return false;
        db.update("update customer set pay_id=? where id=?", id, owner);
        pins.set(owner, c.pin());
        notices.tell(owner, "Your pay ID is " + id + SUFFIX + ". Your payment PIN was set.");
        return true;
    }

    boolean pay(UUID owner, BankCommand c) throws Exception {
        BigDecimal amount = Payments.amount(c.amount(), MAXIMUM);
        Person to = find(owner, c.target());
        if (!payments.authorised(owner, c, true)) return false;
        payments.transfer(owner, c.key(), c.source(), to.account(), amount, "Pay ID", c.note());
        return true;
    }

    void request(UUID owner, BankCommand c) {
        BigDecimal amount = Payments.amount(c.amount(), MAXIMUM);
        Person from = find(owner, c.target());
        Payments.checkNote(c.note());
        check(db.queryForObject("select count(*) from money_request where requester=? and state='open'", Integer.class, owner) < 10,
            "You have 10 open requests. Cancel one first.");
        check(db.queryForObject("select count(*) from money_request where requester=? and payer=? and state='open'", Integer.class, owner, from.id()) < 3,
            "You already have 3 open requests to this person.");
        db.update("insert into money_request(id,requester,payer,account_number,amount,note) values(?,?,?,?,?,nullif(?,''))",
            c.key(), owner, from.id(), c.source(), amount, c.note());
        notices.tell(from.id(), nameOf(owner) + " requested " + Ledger.money(amount) + ".");
    }

    boolean payRequest(UUID owner, BankCommand c) throws Exception {
        var rows = db.queryForList("select * from money_request where id=? and payer=? and state='open'", c.ref(), owner);
        check(!rows.isEmpty(), "This request is no longer open.");
        var request = rows.getFirst();
        if (!payments.authorised(owner, c, true)) return false;
        String note = (String) request.get("note");
        payments.transfer(owner, c.key(), c.source(), (String) request.get("account_number"), (BigDecimal) request.get("amount"), "Pay ID", note == null ? "" : note);
        db.update("update money_request set state='paid',payment=? where id=?", c.key(), c.ref());
        return true;
    }

    void decline(UUID owner, UUID ref) {
        var rows = db.queryForList("update money_request set state='declined' where id=? and payer=? and state='open' returning requester,amount", ref, owner);
        check(!rows.isEmpty(), "This request is no longer open.");
        notices.tell((UUID) rows.getFirst().get("requester"), nameOf(owner) + " declined your request for " + Ledger.money((BigDecimal) rows.getFirst().get("amount")) + ".");
    }

    void cancel(UUID owner, UUID ref) {
        check(db.update("update money_request set state='cancelled' where id=? and requester=? and state='open'", ref, owner) == 1, "This request is no longer open.");
    }

    List<Map<String, Object>> requestsOf(UUID owner) {
        return db.queryForList("""
            select r.id,r.amount,r.note,r.day::text as day,r.payer=? as incoming,c.display_name as person,c.pay_id||'@aroha' as pay_id
            from money_request r join customer c on c.id=case when r.payer=? then r.requester else r.payer end
            where (r.payer=? or r.requester=?) and r.state='open' order by r.created desc
            """, owner, owner, owner, owner);
    }

    private String nameOf(UUID id) {
        return db.queryForObject("select display_name from customer where id=?", String.class, id);
    }
}
