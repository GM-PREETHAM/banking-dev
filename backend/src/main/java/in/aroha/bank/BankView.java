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

    BankView(JdbcTemplate db, Ledger ledger, Payees payees, Loans loans, Schedules schedules, Notices notices,
            Reversals reversals, EndOfDay endOfDay) {
        this.db = db;
        this.ledger = ledger;
        this.payees = payees;
        this.loans = loans;
        this.schedules = schedules;
        this.notices = notices;
        this.reversals = reversals;
        this.endOfDay = endOfDay;
    }

    /** SQL for the reference number printed on receipts, such as AR261226000042. */
    static String reference(String table) {
        return "'AR'||to_char(" + table + ".booked,'YYMMDD')||lpad(" + table + ".serial::text,6,'0')";
    }

    Map<String, Object> customer(UUID id) {
        var result = accountsAndOrders(id, false);
        result.put("verified", ledger.exists("select 1 from customer where id=? and kyc_status='verified'", id));
        result.put("entries", db.queryForList("""
            select p.id,p.ref,p.posted,p.memo,p.ledger,p.other,p.delta,p.value_date::text as day
            from posting p join account a on ledger=account_number where customer_id=? order by p.id desc
            """, id));
        result.put("payees", payees.of(id));
        result.put("rates", Interest.RATES);
        result.put("installments", loans.plan(id));
        result.put("schedules", schedules.of(id));
        result.put("notices", notices.of(id));
        return result;
    }

    Map<String, Object> staff(UUID id) {
        return accountsAndOrders(id, true);
    }

    private Map<String, Object> accountsAndOrders(UUID id, boolean everyone) {
        var result = new HashMap<String, Object>();
        result.put("today", ledger.today().toString());
        var accounts = db.queryForList("""
            select account_number,kind,status,display_name,coalesce((select sum(delta) from posting where ledger=account_number),0) balance
            from account a join customer c on c.id=a.customer_id where (? or customer_id=?) order by a.created_at desc
            """, everyone, id);
        for (var account : accounts) account.put("available", ledger.available((String) account.get("account_number")));
        result.put("accounts", accounts);
        var orders = db.queryForList("select i.*,i.due::text as maturity,i.booked::text as day," + reference("i") + " as reference,"
            + "i.due<=bank_date() as ready,bank_date()-(i.due-90) as held,o.reference as original from instruction i"
            + " left join lateral (select " + reference("x") + " as reference from instruction x where x.id=i.reverses) o on true"
            + " where (? or i.owner=?) order by i.created desc,i.serial desc", everyone, id);
        for (var order : orders) {
            order.put("interest", Products.interest(order));
            if (order.get("term") != null && order.get("state").equals("approved")) order.put("payoff", loans.payoff((UUID) order.get("id")));
        }
        result.put("orders", orders);
        return result;
    }

    Map<String, Object> admin() {
        return Map.of(
            "today", ledger.today().toString(),
            "checks", ledger.reconcile(),
            "closes", endOfDay.history(),
            "reversals", reversals.pending(),
            "totals", db.queryForList("select memo,count(*) entries,sum(amount) volume from journal group by memo order by memo"),
            "trial", db.queryForList("""
                select ledger,sum(greatest(-delta,0)) debit,sum(greatest(delta,0)) credit,sum(delta) net
                from posting group by ledger order by ledger
                """),
            "users", db.queryForList("select role,count(*) total from identity_login group by role"),
            "audit", db.queryForList("""
                select login,action,b.created from bank_command b join identity_login l on l.customer_id=b.actor
                order by created desc limit 50
                """));
    }
}
