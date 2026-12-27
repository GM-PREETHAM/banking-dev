package in.aroha.bank;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Clears the public demo and fills it with sample customers and five months of banking. */
@Component
class DemoData {
    private static final UUID CUSTOMER = DemoMode.SHARED.get("CUSTOMER"), STAFF = DemoMode.SHARED.get("STAFF"), ADMIN = DemoMode.SHARED.get("ADMIN");
    private static final String SAVINGS = "410000000001", CURRENT = "410000000002", RAVI = "410000000003", RENT = "410000000004";
    private static final int DAYS = 150;
    private final JdbcTemplate db;
    private final DemoMode mode;
    private final Ledger ledger;
    private final Loans loans;
    private final EndOfDay endOfDay;
    private final String ownerCode;

    DemoData(JdbcTemplate db, DemoMode mode, Ledger ledger, Loans loans, EndOfDay endOfDay, @Value("${aroha.owner-code:}") String ownerCode) {
        this.db = db;
        this.mode = mode;
        this.ledger = ledger;
        this.loans = loans;
        this.endOfDay = endOfDay;
        this.ownerCode = ownerCode.strip();
    }

    /** Resets once a day, after 4 am in India. Returns whether it did. */
    @Transactional(rollbackFor = Exception.class)
    public boolean resetIfDue() throws Exception {
        requireOnline();
        ledger.lock();
        if (ledger.exists("""
                select 1 from demo_reset where done>=date_trunc('day',now() at time zone 'Asia/Kolkata' - interval '4 hours') at time zone 'Asia/Kolkata' + interval '4 hours'
                """)) return false;
        reset();
        return true;
    }

    @Transactional(rollbackFor = Exception.class)
    public void reset() throws Exception {
        requireOnline();
        ledger.lock();
        // Never clear a database that was not made for the demo, such as a local copy with real sign-ins.
        if (!ledger.exists("select 1 from demo_reset") && ledger.exists("select 1 from customer"))
            throw new IllegalStateException("This database already holds other data, so the demo will not use it.");
        clear();
        people();
        history();
        waiting();
        db.update("insert into demo_reset default values on conflict(one) do update set done=now()");
    }

    private void requireOnline() {
        if (!mode.online()) throw new IllegalStateException("The demo reset only runs online.");
    }

    /** Removes everything except the owner's own sign-in. */
    private void clear() throws Exception {
        db.execute("""
            truncate money_request,beneficiary,loan_application,journal,loan_installment,instruction,schedule,notice,accrual,day_close,bank_command,payee,risk_alert,kyc_case,account restart identity
            """);
        String visitors = "not exists(select 1 from identity_login o where o.customer_id=%s and o.role<>'CUSTOMER' and o.customer_id not in (?,?,?)"
            + " and not exists(select 1 from customer t where t.id=o.customer_id and t.tenant is not null))";
        db.update("delete from device_session d where " + visitors.formatted("d.owner_id"), CUSTOMER, STAFF, ADMIN);
        db.update("delete from login_event e where " + visitors.formatted("e.customer_id"), CUSTOMER, STAFF, ADMIN);
        db.update("delete from identity_login l where l.role='CUSTOMER' or l.customer_id in (?,?,?) or l.customer_id in (select id from customer where tenant is not null)", CUSTOMER, STAFF, ADMIN);
        db.update("delete from customer c where not exists(select 1 from identity_login l where l.customer_id=c.id)");
        db.execute("alter sequence demo_number restart with 410000000010");

        db.update("delete from access_invite where role='ADMIN' and expires_at='infinity'");
        if (ownerCode.length() >= 20 && !ledger.exists("select 1 from identity_login where role='ADMIN'"))
            db.update("insert into access_invite(digest,role,expires_at) values(?,'ADMIN','infinity')",
                MessageDigest.getInstance("SHA-256").digest(ownerCode.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private void people() {
        db.update("update bank_day set business_date=current_date-?", DAYS);
        person(CUSTOMER, "Ananya Rao", "verified");
        person(STAFF, "Branch staff", "pending");
        person(ADMIN, "Bank administrator", "pending");
        // No password matches '!', and a blank authenticator cannot sign in.
        DemoMode.SHARED.forEach((role, id) -> db.update(
            "insert into identity_login(customer_id,login,password_hash,otp_secret,last_step,role) values(?,?,'!','',0,?)",
            id, "demo-" + role.toLowerCase(), role));
        UUID ravi = UUID.randomUUID(), landlord = UUID.randomUUID();
        person(ravi, "Ravi Kumar", "verified");
        person(landlord, "Lakshmi Iyer", "verified");
        account(CUSTOMER, SAVINGS, "Savings", "active");
        account(CUSTOMER, CURRENT, "Current", "active");
        account(ravi, RAVI, "Savings", "active");
        account(landlord, RENT, "Current", "active");
        account(ravi, "410000000005", "Current", "pending");
        db.update("update customer set pay_id=case id when ? then 'ananya' when ? then 'ravi' else 'lakshmi' end where id in (?,?,?)", CUSTOMER, ravi, CUSTOMER, ravi, landlord);
        payee("Ravi", RAVI);
        payee("House rent", RENT);
    }

    /** Lives through the months a day at a time, so interest, EMIs and rent come from the real end-of-day engine. */
    private void history() {
        int[] spent = {6500, 8200, 5400, 9100, 7300}, sent = {4200, 6100, 3500, 7800, 5200};
        db.update("""
            insert into schedule(id,owner,source,target,amount,every,starts,next_date,times) values(?,?,?,?,18000,'Month',bank_date()+5,bank_date()+5,24)
            """, UUID.randomUUID(), CUSTOMER, SAVINGS, RENT);
        for (int day = 0; day < DAYS; day++) {
            int month = day / 30;
            switch (day % 30) {
                case 1 -> move("Deposit", 62000);
                case 12 -> move("Withdrawal", spent[month]);
                case 20 -> move("Transfer", sent[month]);
                default -> { }
            }
            if (day == 40) between(SAVINGS, CURRENT, 15000);
            if (day == 89) product("RD", 2000);
            if (day == 100) loan();
            if (day == 110) product("FD", 25000);
            endOfDay.closeDays(null, 1);
        }
        // These happened over months, so they must not count as a burst of requests today.
        db.update("update instruction set created=booked");
        db.update("update notice set seen=true where id<(select max(id)-2 from notice)");
    }

    /** Leaves something for each role to do. */
    private void waiting() {
        insert("Deposit", null, 5000, "pending", null);
        insert("Transfer", RAVI, 55000, "pending", null);
        db.update("insert into risk_alert(owner_id,reason) values(?,'High value Transfer')", CUSTOMER);

        UUID twice = insert("Deposit", null, 1500, "approved", STAFF);
        ledger.post(twice, "Deposit", "Cash", SAVINGS, BigDecimal.valueOf(1500));
        db.update("""
            insert into instruction(id,owner,operation,source,amount,state,reverses,reason,maker) values(?,?,'Reversal',?,1500,'pending',?,'Cash was counted twice',?)
            """, UUID.randomUUID(), CUSTOMER, SAVINGS, twice, STAFF);

        UUID applicant = UUID.randomUUID();
        person(applicant, "Meera Nair", "pending");
        db.update("""
            insert into kyc_case(customer_id,full_name,birth_date,address,pin,evidence) values(?,'Meera Nair','1996-04-12','12 Sample Road, Bengaluru','560001','Passport')
            """, applicant);
    }

    private void person(UUID id, String name, String kyc) {
        db.update("insert into customer(id,display_name,kyc_status) values(?,?,?)", id, name, kyc);
    }

    private void account(UUID owner, String number, String kind, String status) {
        db.update("insert into account(branch_id,customer_id,account_number,kind,status) select id,?,?,?,? from branch where code='BLR01'",
            owner, number, kind, status);
    }

    private void payee(String name, String account) {
        db.update("insert into payee(id,owner,nickname,account_number) values(?,?,?,?)", UUID.randomUUID(), CUSTOMER, name, account);
    }

    private UUID insert(String operation, String target, int amount, String state, UUID reviewer) {
        UUID id = UUID.randomUUID();
        db.update("insert into instruction(id,owner,operation,source,target,amount,state,reviewer) values(?,?,?,?,?,?,?,?)",
            id, CUSTOMER, operation, SAVINGS, target, amount, state, reviewer);
        return id;
    }

    private void move(String operation, int amount) {
        if (operation.equals("Transfer")) {
            between(SAVINGS, RAVI, amount);
            return;
        }
        UUID id = insert(operation, null, amount, "approved", STAFF);
        boolean in = operation.equals("Deposit");
        ledger.post(id, operation, in ? "Cash" : SAVINGS, in ? SAVINGS : "Cash", BigDecimal.valueOf(amount));
    }

    private void between(String from, String to, int amount) {
        ledger.post(insert("Transfer", to, amount, "approved", null), "Transfer", from, to, BigDecimal.valueOf(amount));
    }

    private void product(String kind, int amount) {
        UUID id = insert(kind, null, amount, "approved", null);
        db.update("update instruction set due=bank_date()+90,paid=1,rate=? where id=?", Interest.RATES.get(kind), id);
        ledger.post(id, kind, SAVINGS, kind, BigDecimal.valueOf(amount));
    }

    private void loan() {
        UUID id = insert("Loan", null, 60000, "approved", STAFF);
        db.update("update instruction set term=6,rate=? where id=?", Interest.RATES.get("Loan"), id);
        ledger.post(id, "Loan", "Loans", SAVINGS, BigDecimal.valueOf(60000));
        loans.start(db.queryForMap("select * from instruction where id=?", id));
    }
}
