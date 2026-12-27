package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** The append-only, double-entry journal. Balances are always calculated from it. */
@Component
class Ledger {
    private final JdbcTemplate db;

    Ledger(JdbcTemplate db) {
        this.db = db;
    }

    /** The bank's business date, which end-of-day processing moves forward. */
    LocalDate today() {
        return db.queryForObject("select bank_date()", LocalDate.class);
    }

    /** Only one change runs at a time in this single-branch sandbox, so balance checks cannot race. */
    void lock() {
        db.execute("select pg_advisory_xact_lock(782419)");
    }

    BigDecimal balance(String account) {
        return db.queryForObject("select coalesce(sum(delta),0) from posting where ledger=?", BigDecimal.class, account);
    }

    /** The balance less money held for withdrawals and transfers that are waiting for approval. */
    BigDecimal available(String account) {
        return balance(account).subtract(db.queryForObject("""
            select coalesce(sum(amount),0) from instruction
            where source=? and state='pending' and operation in ('Withdrawal','Transfer','Bank transfer')
            """, BigDecimal.class, account));
    }

    /** Moves money from the debit ledger to the credit ledger. Customer accounts cannot spend more than is available. */
    void post(UUID ref, String memo, String debit, String credit, BigDecimal amount) {
        if (isCustomerAccount(debit)) check(available(debit).compareTo(amount) >= 0, "Insufficient available funds.");
        db.update("insert into journal(ref,memo,debit,credit,amount) values(?,?,?,?,?)", ref, memo, debit, credit, amount);
    }

    /** Whether an automatic debit can go ahead. */
    boolean canPay(String account, BigDecimal amount) {
        return isActive(account) && available(account).compareTo(amount) >= 0;
    }

    boolean exists(String sql, Object... args) {
        return Boolean.TRUE.equals(db.queryForObject("select exists(" + sql + ")", Boolean.class, args));
    }

    boolean isActive(String account) {
        return exists("select 1 from account where account_number=? and status='active'", account);
    }

    boolean owns(UUID owner, String account) {
        return exists("select 1 from account where customer_id=? and account_number=?", owner, account);
    }

    static boolean isCustomerAccount(String ledger) {
        return ledger.matches("[0-9]+");
    }

    static String money(BigDecimal amount) {
        String[] parts = amount.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().split("[.]");
        // Indian grouping: the last three digits, then pairs, such as 3,00,000.
        return "₹" + parts[0].replaceAll("(?<=[0-9])(?=([0-9]{2})*[0-9]{3}$)", ",") + "." + parts[1];
    }

    /** Compares the ledger with the product and loan records. Every row should agree. */
    List<Map<String, Object>> reconcile() {
        return db.queryForList("""
            with l as (select ledger,sum(delta) total from posting group by ledger),
            c(name,ledger,records) as (
             select 'All debits and credits',(select coalesce(sum(delta),0) from posting),0::numeric
             union all select 'Fixed deposits',coalesce((select total from l where ledger='FD'),0),
              (select coalesce(sum(amount),0) from instruction where operation='FD' and state='approved')
             union all select 'Recurring deposits',coalesce((select total from l where ledger='RD'),0),
              (select coalesce(sum(amount*paid),0) from instruction where operation='RD' and state='approved')
             union all select 'Loans outstanding',-coalesce((select total from l where ledger='Loans'),0),
              (select coalesce(sum(amount),0) from instruction where operation='Loan' and state='approved' and term is null)
              +(select coalesce(sum(principal),0) from loan_installment where paid is null and loan in (select id from instruction where state='approved'))
             union all select 'NEFT waiting to settle',coalesce((select total from l where ledger='NEFT clearing'),0),
              (select coalesce(sum(amount),0) from instruction where operation='Bank transfer' and channel='NEFT' and state='approved' and paid=0)
             union all select 'Overdrawn customer accounts',(select count(*) from l where ledger ~ '^[0-9]+$' and total<0),0
            ) select name as check,ledger,records,ledger=records as ok from c
            """);
    }
}
