package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Staff actions: account status changes and request approvals. */
@Component
class StaffDesk {
    private final JdbcTemplate db;
    private final Ledger ledger;

    StaffDesk(JdbcTemplate db, Ledger ledger) {
        this.db = db;
        this.ledger = ledger;
    }

    void handle(UUID staff, BankCommand c) {
        switch (c.action()) {
            case "Activate" -> changeStatus(c.source(), "pending", "active");
            case "Freeze" -> changeStatus(c.source(), "active", "frozen");
            case "Unfreeze" -> changeStatus(c.source(), "frozen", "active");
            case "Close" -> {
                boolean busy = ledger.exists("""
                    select 1 from instruction where source=? and (state='pending' or (state='approved' and due is not null))
                    """, c.source());
                check(ledger.balance(c.source()).signum() == 0 && !busy, "Clear balances, requests and products before closing.");
                changeStatus(c.source(), "active", "closed");
            }
            case "Approve" -> review(staff, c.ref(), true);
            case "Decline" -> review(staff, c.ref(), false);
            default -> throw new Invalid("Invalid staff action.");
        }
    }

    private void changeStatus(String account, String from, String to) {
        check(db.update("update account set status=? where account_number=? and status=?", to, account, from) == 1, "Refresh the account list.");
    }

    private void review(UUID staff, UUID ref, boolean approve) {
        var rows = db.queryForList("select * from instruction where id=? and state='pending' and owner<>?", ref, staff);
        check(!rows.isEmpty(), "Request already reviewed or unavailable.");
        var request = rows.getFirst();
        if (approve) {
            String operation = (String) request.get("operation");
            String account = (String) request.get("source");
            BigDecimal amount = (BigDecimal) request.get("amount");
            check(ledger.isActive(account), "Account is not active.");
            switch (operation) {
                case "Withdrawal" -> ledger.post(ref, operation, account, "Cash", amount);
                case "Loan" -> ledger.post(ref, operation, "Loans", account, amount);
                default -> ledger.post(ref, operation, "Cash", account, amount);
            }
        }
        db.update("update instruction set reviewer=?,state=?,due=case when operation='Loan' and ? then current_date+90 end where id=?",
            staff, approve ? "approved" : "declined", approve, ref);
    }
}
