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

    BankView(JdbcTemplate db, Ledger ledger, Payees payees) {
        this.db = db;
        this.ledger = ledger;
        this.payees = payees;
    }

    Map<String, Object> customer(UUID id) {
        var result = accountsAndOrders(id, false);
        result.put("verified", ledger.exists("select 1 from customer where id=? and kyc_status='verified'", id));
        result.put("entries", db.queryForList("""
            select p.* from posting p join account a on ledger=account_number where customer_id=? order by p.id desc
            """, id));
        result.put("payees", payees.of(id));
        result.put("rates", Interest.RATES);
        return result;
    }

    Map<String, Object> staff(UUID id) {
        return accountsAndOrders(id, true);
    }

    private Map<String, Object> accountsAndOrders(UUID id, boolean everyone) {
        var result = new HashMap<String, Object>();
        result.put("accounts", db.queryForList("""
            select account_number,kind,status,display_name,coalesce((select sum(delta) from posting where ledger=account_number),0) balance
            from account a join customer c on c.id=a.customer_id where (? or customer_id=?) order by a.created_at desc
            """, everyone, id));
        var orders = db.queryForList("""
            select *,due::text as maturity,due<=current_date as ready,current_date-(due-90) as held
            from instruction where (? or owner=?) order by created desc
            """, everyone, id);
        for (var order : orders) order.put("interest", Products.interest(order));
        result.put("orders", orders);
        return result;
    }

    Map<String, Object> admin() {
        return Map.of(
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
