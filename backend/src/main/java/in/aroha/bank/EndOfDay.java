package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Closes the business day: savings interest, then the next day's deposits, EMIs, installments and scheduled payments,
 * and finally a check that the ledger agrees with the product records.
 */
@Component
class EndOfDay {
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Products products;
    private final Loans loans;
    private final Schedules schedules;
    private final Notices notices;
    private final BankTransfers bankTransfers;
    private final Visitors visitors;

    EndOfDay(JdbcTemplate db, Ledger ledger, Products products, Loans loans, Schedules schedules, Notices notices,
            BankTransfers bankTransfers, Visitors visitors) {
        this.db = db;
        this.ledger = ledger;
        this.products = products;
        this.loans = loans;
        this.schedules = schedules;
        this.notices = notices;
        this.bankTransfers = bankTransfers;
        this.visitors = visitors;
    }

    @Transactional
    public void run(UUID admin, int days) {
        check(days == 1 || days == 30, "Close 1 or 30 days.");
        // Online, the calendar is shared, so visitors cannot run it far ahead.
        check(!visitors.managed(admin) || !ledger.exists("select 1 where bank_date()+?>current_date+62", days), "The bank's date is already two months ahead.");
        closeDays(admin, days);
    }

    void closeDays(UUID admin, int days) {
        ledger.lock();
        for (int i = 0; i < days; i++) closeDay(admin);
    }

    /** Closes one day if the business date is behind the calendar. Returns false when it has caught up. */
    @Transactional
    public boolean closeIfBehind() {
        ledger.lock();
        if (!Boolean.TRUE.equals(db.queryForObject("select bank_date()<current_date", Boolean.class))) return false;
        closeDay(null);
        return true;
    }

    private void closeDay(UUID admin) {
        LocalDate day = ledger.today();
        int settled = bankTransfers.settle();
        accrueSavings(day);
        BigDecimal interest = day.plusDays(1).getDayOfMonth() == 1 ? creditSavings() : BigDecimal.ZERO;
        db.update("update bank_day set business_date=business_date+1");

        int matured = products.payMatured();
        int[] emis = loans.collectDue();
        int collected = emis[0] + products.collectInstallments();
        int payments = settled + schedules.run();
        boolean balanced = ledger.reconcile().stream().allMatch(row -> (Boolean) row.get("ok"));
        db.update("insert into day_close(day,closed_by,payments,collected,missed,matured,interest,balanced) values(?,?,?,?,?,?,?,?)",
            day, admin, payments, collected, emis[1], matured, interest, balanced);
    }

    /** Savings earn interest on each day's closing balance. */
    private void accrueSavings(LocalDate day) {
        db.update("""
            insert into accrual(account_number,day,amount)
            select account_number,?,round(balance*?/36500,6) from (
             select a.account_number,sum(p.delta) balance from account a join posting p on p.ledger=a.account_number
             where a.kind='Savings' and a.status in ('active','frozen') group by a.account_number) b
            where balance>0 on conflict do nothing
            """, day, Interest.RATES.get("Savings"));
    }

    /** Pays the month's interest into each savings account. */
    private BigDecimal creditSavings() {
        BigDecimal total = BigDecimal.ZERO;
        for (var row : db.queryForList("""
                select a.account_number,a.customer_id,round(sum(c.amount),2) as amount from accrual c join account a using(account_number)
                where not c.credited and a.status<>'closed' group by a.account_number,a.customer_id having round(sum(c.amount),2)>0
                """)) {
            UUID ref = UUID.randomUUID(), owner = (UUID) row.get("customer_id");
            String account = (String) row.get("account_number");
            BigDecimal amount = (BigDecimal) row.get("amount");
            db.update("insert into instruction(id,owner,operation,source,amount,state) values(?,?,'Interest',?,?,'approved')", ref, owner, account, amount);
            ledger.post(ref, "Savings interest", "Interest expense", account, amount);
            db.update("update accrual set credited=true where account_number=?", account);
            notices.tell(owner, "Savings interest of " + Ledger.money(amount) + " was added to account " + account + ".");
            total = total.add(amount);
        }
        return total;
    }

    List<Map<String, Object>> history() {
        return db.queryForList("""
            select day::text as day,coalesce(login,'Automatic') as closed_by,payments,collected,missed,matured,interest,
            case when balanced then 'Yes' else 'NO' end as balanced from day_close left join identity_login on customer_id=closed_by
            order by day_close.day desc limit 60
            """);
    }
}
