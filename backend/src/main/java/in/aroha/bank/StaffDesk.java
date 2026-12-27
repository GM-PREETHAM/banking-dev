package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Staff actions: account status changes, request approvals and asking for reversals. */
@Component
class StaffDesk {
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Loans loans;
    private final Payments payments;
    private final Reversals reversals;
    private final Notices notices;
    private final Visitors visitors;
    private final BankTransfers bankTransfers;

    StaffDesk(JdbcTemplate db, Ledger ledger, Loans loans, Payments payments, Reversals reversals, Notices notices,
            Visitors visitors, BankTransfers bankTransfers) {
        this.db = db;
        this.ledger = ledger;
        this.loans = loans;
        this.payments = payments;
        this.reversals = reversals;
        this.notices = notices;
        this.visitors = visitors;
        this.bankTransfers = bankTransfers;
    }

    void handle(UUID staff, BankCommand c) {
        visitors.checkReach(staff, c.source(), c.ref());
        switch (c.action()) {
            case "Activate" -> changeStatus(c.source(), "pending", "active");
            case "Freeze" -> changeStatus(c.source(), "active", "frozen");
            case "Unfreeze" -> changeStatus(c.source(), "frozen", "active");
            case "Close" -> {
                boolean busy = ledger.exists("""
                    select 1 from instruction where source=? and (state='pending' or (state='approved' and (due is not null or operation='Bank transfer' and paid=0)))
                    union all select 1 from schedule where source=? and state='active'
                    """, c.source(), c.source());
                check(ledger.balance(c.source()).signum() == 0 && !busy, "Clear balances, requests, schedules and products before closing.");
                changeStatus(c.source(), "active", "closed");
            }
            case "Approve" -> review(staff, c.ref(), true);
            case "Decline" -> review(staff, c.ref(), false);
            case "Reverse" -> reversals.request(staff, c);
            default -> throw new Invalid("Invalid staff action.");
        }
    }

    private void changeStatus(String account, String from, String to) {
        check(db.update("update account set status=? where account_number=? and status=?", to, account, from) == 1, "Refresh the account list.");
        notices.tellAccountOwner(account, "Account " + account + " is now " + to + ".");
    }

    private void review(UUID staff, UUID ref, boolean approve) {
        var rows = db.queryForList("select * from instruction where id=? and state='pending' and operation<>'Reversal' and owner<>?", ref, staff);
        check(!rows.isEmpty(), "Request already reviewed or unavailable.");
        var request = rows.getFirst();
        UUID owner = (UUID) request.get("owner");
        String operation = (String) request.get("operation");
        String account = (String) request.get("source");
        String target = (String) request.get("target");
        BigDecimal amount = (BigDecimal) request.get("amount");
        // Leaving the pending state releases the hold on this money before it is posted.
        db.update("update instruction set reviewer=?,state=? where id=?", staff, approve ? "approved" : "declined", ref);
        notices.tell(owner, "Your " + operation.toLowerCase() + " of " + Ledger.money(amount) + " was " + (approve ? "approved." : "declined."));
        if (!approve) return;

        check(ledger.isActive(account), "Account is not active.");
        switch (operation) {
            case "Withdrawal" -> ledger.post(ref, operation, account, "Cash", amount);
            case "Transfer" -> {
                check(ledger.isActive(target), "The recipient account is not active.");
                ledger.post(ref, operation, account, target, amount);
                payments.announceTransfer(owner, target, amount);
            }
            case "Bank transfer" -> bankTransfers.release(ref);
            case "Loan" -> {
                ledger.post(ref, operation, "Loans", account, amount);
                loans.start(request);
            }
            default -> ledger.post(ref, operation, "Cash", account, amount);
        }
    }
}
