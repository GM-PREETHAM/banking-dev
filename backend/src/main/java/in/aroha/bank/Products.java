package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Repaying loans, paying RD installments and collecting matured deposits. */
@Component
class Products {
    private final JdbcTemplate db;
    private final Ledger ledger;

    Products(JdbcTemplate db, Ledger ledger) {
        this.db = db;
        this.ledger = ledger;
    }

    void service(UUID owner, BankCommand c) {
        var rows = db.queryForList("""
            select *, due<=current_date as ready, current_date>=due-90+paid*30 as payable, current_date-(due-90) as held
            from instruction where id=? and source=? and owner=? and state='approved' and due is not null
            """, c.ref(), c.source(), owner);
        check(!rows.isEmpty(), "Product is unavailable.");
        var product = rows.getFirst();
        switch (c.action()) {
            case "Installment" -> payInstallment(product);
            case "Repay" -> repay(product);
            default -> collect(product);
        }
    }

    private void payInstallment(Map<String, Object> p) {
        check(p.get("operation").equals("RD") && (Integer) p.get("paid") < Interest.RD_INSTALLMENTS && (Boolean) p.get("payable"),
            "Installment not yet due.");
        ledger.post(id(p), "RD installment", source(p), "RD", amount(p));
        db.update("update instruction set paid=paid+1 where id=?", id(p));
    }

    private void repay(Map<String, Object> p) {
        check(p.get("operation").equals("Loan"), "Select a loan.");
        ledger.post(id(p), "Loan repayment", source(p), "Loans", amount(p));
        BigDecimal interest = interest(p);
        if (interest.signum() > 0) ledger.post(id(p), "Loan interest", source(p), "Interest income", interest);
        settle(p);
    }

    private void collect(Map<String, Object> p) {
        String operation = (String) p.get("operation");
        int paid = (Integer) p.get("paid");
        check(!operation.equals("Loan") && (Boolean) p.get("ready") && paid == (operation.equals("RD") ? Interest.RD_INSTALLMENTS : 1),
            "Deposit not ready.");
        ledger.post(id(p), "Maturity", operation, source(p), amount(p).multiply(BigDecimal.valueOf(paid)));
        BigDecimal interest = interest(p);
        if (interest.signum() > 0) ledger.post(id(p), "Interest earned", "Interest expense", source(p), interest);
        settle(p);
    }

    private void settle(Map<String, Object> p) {
        db.update("update instruction set state='settled' where id=?", id(p));
    }

    /** Interest due on a product row that includes its rate and days held. */
    static BigDecimal interest(Map<String, Object> p) {
        int held = p.get("held") == null ? 0 : ((Number) p.get("held")).intValue();
        return Interest.on((String) p.get("operation"), amount(p), (BigDecimal) p.get("rate"), held);
    }

    private static UUID id(Map<String, Object> p) { return (UUID) p.get("id"); }
    private static String source(Map<String, Object> p) { return (String) p.get("source"); }
    private static BigDecimal amount(Map<String, Object> p) { return (BigDecimal) p.get("amount"); }
}
