package in.aroha.bank;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Read-only data for each role's screens. */
@Component
class BankView {
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Payees payees;
    private final Loans loans;
    private final Schedules schedules;
    private final Notices notices;
    private final Reversals reversals;
    private final EndOfDay endOfDay;
    private final PayDesk payDesk;
    private final BankTransfers bankTransfers;
    private final Visitors visitors;
    private final DemoMode demo;
    private final Pins pins;

    BankView(JdbcTemplate db, Ledger ledger, Payees payees, Loans loans, Schedules schedules, Notices notices,
            Reversals reversals, EndOfDay endOfDay, PayDesk payDesk, BankTransfers bankTransfers, Visitors visitors, DemoMode demo, Pins pins) {
        this.db = db;
        this.ledger = ledger;
        this.payees = payees;
        this.loans = loans;
        this.schedules = schedules;
        this.notices = notices;
        this.reversals = reversals;
        this.endOfDay = endOfDay;
        this.payDesk = payDesk;
        this.bankTransfers = bankTransfers;
        this.visitors = visitors;
        this.demo = demo;
        this.pins = pins;
    }

    /** SQL for the reference number printed on receipts, such as AR261226000042. */
    static String reference(String table) {
        return "'AR'||to_char(" + table + ".booked,'YYMMDD')||lpad(" + table + ".serial::text,6,'0')";
    }

    Map<String, Object> customer(UUID id) {
        var result = accountsAndOrders(id, false);
        result.put("verified", ledger.exists("select 1 from customer where id=? and kyc_status='verified'", id));
        result.put("entries", db.queryForList("""
            select p.id,p.ref,p.posted,p.memo,p.ledger,p.other,p.delta,p.value_date::text as day,i.channel,i.note,other.display_name as person
            from posting p join account a on ledger=account_number join instruction i on i.id=p.ref
            left join account oa on oa.account_number=p.other left join customer other on other.id=oa.customer_id where a.customer_id=? order by p.id desc
            """, id));
        result.put("payees", payees.of(id));
        result.put("rates", Interest.RATES);
        result.put("installments", loans.plan(id));
        result.put("schedules", schedules.of(id));
        result.put("notices", notices.of(id));
        result.put("requests", payDesk.requestsOf(id));
        result.put("beneficiaries", bankTransfers.of(id));
        result.put("billers", Bills.BILLERS);
        result.put("loans", LoanDesk.PRODUCTS);
        String payId = db.queryForObject("select pay_id from customer where id=?", String.class, id);
        result.put("payId", payId == null ? "" : payId + "@aroha");
        result.put("pinSet", pins.isSet(id) || demo.shared(id));
        // How this customer approves payments: nothing on the shared sample, a PIN for visitors, or an authenticator code.
        result.put("approve", demo.shared(id) ? "none" : visitors.managed(id) ? "pin" : "code");
        return result;
    }

    Map<String, Object> staff(UUID id) {
        return accountsAndOrders(id, true);
    }

    private Map<String, Object> accountsAndOrders(UUID id, boolean everyone) {
        var result = new HashMap<String, Object>();
        UUID tenant = visitors.tenant(id);
        result.put("today", ledger.today().toString());
        var accounts = db.queryForList("""
            select account_number,kind,status,display_name,coalesce((select sum(delta) from posting where ledger=account_number),0) balance
            from account a join customer c on c.id=a.customer_id
            where customer_id=? or (? and c.tenant is not distinct from ?::uuid) order by a.created_at desc
            """, id, everyone, tenant);
        for (var account : accounts) account.put("available", ledger.available((String) account.get("account_number")));
        result.put("accounts", accounts);
        var orders = db.queryForList("select i.*,i.due::text as maturity,i.booked::text as day," + reference("i") + " as reference,"
            + "i.due<=bank_date() as ready,bank_date()-(i.due-90) as held,o.reference as original,"
            + "l.kind as loan_kind,l.purpose,l.employment,l.income,l.obligations,l.emi as planned_emi,l.share,c.display_name as customer,t.display_name as person"
            + " from instruction i join customer c on c.id=i.owner left join loan_application l on l.loan=i.id"
            + " left join account ta on ta.account_number=i.target left join customer t on t.id=ta.customer_id"
            + " left join lateral (select " + reference("x") + " as reference from instruction x where x.id=i.reverses) o on true"
            + " where i.owner=? or (? and c.tenant is not distinct from ?::uuid) order by i.created desc,i.serial desc", id, everyone, tenant);
        for (var order : orders) {
            order.put("interest", Products.interest(order));
            if (order.get("term") != null && order.get("state").equals("approved")) order.put("payoff", loans.payoff((UUID) order.get("id")));
        }
        result.put("orders", orders);
        return result;
    }

    Map<String, Object> admin(UUID id) {
        UUID tenant = visitors.tenant(id);
        return Map.of(
            "today", ledger.today().toString(),
            "checks", ledger.reconcile(),
            "closes", endOfDay.history(),
            "reversals", reversals.pending(tenant),
            "totals", db.queryForList("select memo,count(*) entries,sum(amount) volume from journal group by memo order by memo"),
            "trial", db.queryForList("""
                select ledger,sum(greatest(-delta,0)) debit,sum(greatest(delta,0)) credit,sum(delta) net
                from posting group by ledger order by ledger
                """),
            "users", db.queryForList("select role,count(*) total from identity_login group by role"),
            "audit", db.queryForList("""
                select login,action,b.created from bank_command b join identity_login l on l.customer_id=b.actor join customer c on c.id=b.actor
                where c.tenant is not distinct from ?::uuid order by b.created desc limit 50
                """, tenant));
    }
}
