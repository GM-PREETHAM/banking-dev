package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Corrects a mistake by posting the opposite entry. Nothing in the journal is changed or deleted.
 * A staff member asks for the reversal and an administrator decides.
 */
@Component
class Reversals {
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Notices notices;
    private final Visitors visitors;

    Reversals(JdbcTemplate db, Ledger ledger, Notices notices, Visitors visitors) {
        this.db = db;
        this.ledger = ledger;
        this.notices = notices;
        this.visitors = visitors;
    }

    void request(UUID staff, BankCommand c) {
        check(c.name().length() >= 4 && c.name().length() <= 200, "Give a reason of 4 to 200 characters.");
        for (UUID receiver : db.queryForList("select a.customer_id from instruction i join account a on a.account_number=i.target where i.id=?", UUID.class, c.ref()))
            check(visitors.sameTenant(staff, receiver), "This money went to someone outside your branch, so it cannot be taken back.");
        check(!ledger.exists("select 1 from instruction where reverses=? and state in ('pending','approved')", c.ref()),
            "A reversal is already in progress for this payment.");
        int added = db.update("""
            insert into instruction(id,owner,operation,source,target,amount,state,reverses,reason,maker)
            select ?,owner,'Reversal',source,target,amount,'pending',id,?,? from instruction
            where id=? and state='approved' and operation in ('Deposit','Withdrawal','Transfer') and owner<>?
            """, c.key(), c.name(), staff, c.ref(), staff);
        check(added == 1, "Only completed deposits, withdrawals and transfers can be reversed.");
    }

    List<Map<String, Object>> pending(UUID tenant) {
        return db.queryForList("select r.id,o.operation,r.amount,r.source,r.target,r.reason,l.login as requested_by,"
            + BankView.reference("o") + " as reference from instruction r join instruction o on o.id=r.reverses"
            + " join identity_login l on l.customer_id=r.maker join customer c on c.id=r.owner"
            + " where r.state='pending' and c.tenant is not distinct from ?::uuid order by r.created", tenant);
    }

    void decide(UUID admin, UUID ref, boolean approve) {
        visitors.checkReach(admin, "", ref);
        var rows = db.queryForList("""
            select r.id,r.owner,r.amount,r.reverses,o.operation,o.state as original from instruction r join instruction o on o.id=r.reverses
            where r.id=? and r.state='pending' and r.maker<>? and r.owner<>?
            """, ref, admin, admin);
        check(!rows.isEmpty(), "Reversal already reviewed or unavailable.");
        var reversal = rows.getFirst();
        UUID original = (UUID) reversal.get("reverses");
        db.update("update instruction set state=?,reviewer=? where id=?", approve ? "approved" : "declined", admin, ref);
        if (!approve) return;

        check(reversal.get("original").equals("approved"), "The original payment has changed.");
        for (var entry : db.queryForList("select debit,credit,amount from journal where ref=?", original)) {
            String debit = (String) entry.get("credit"), credit = (String) entry.get("debit");
            for (String account : List.of(debit, credit))
                check(!ledger.exists("select 1 from account where account_number=? and status='closed'", account), "An account in this payment is closed.");
            ledger.post(ref, "Reversal", debit, credit, (BigDecimal) entry.get("amount"));
            for (String account : List.of(debit, credit))
                notices.tellAccountOwner(account, "A " + ((String) reversal.get("operation")).toLowerCase() + " of "
                    + Ledger.money((BigDecimal) entry.get("amount")) + " was reversed on account " + account + ".");
        }
        db.update("update instruction set state='reversed' where id=?", original);
    }
}
