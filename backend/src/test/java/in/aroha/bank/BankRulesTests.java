package in.aroha.bank;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Each test enrolls its own customer and staff member in the aroha_test schema. */
@SpringBootTest
@ActiveProfiles("test")
@Import(CleanSchema.class)
class BankRulesTests {
    @Autowired Bank bank;
    @Autowired Ledger ledger;
    @Autowired Identity identity;
    @Autowired Kyc kyc;
    @Autowired Limiter limiter;
    @Autowired EndOfDay endOfDay;
    @Autowired Factor factor;
    @Autowired JdbcTemplate db;

    UUID customer, staff;
    byte[] secret;
    String savings, current;

    @BeforeEach
    void setUp() throws Exception {
        limiter.clear();
        secret = factor.random(20);
        customer = person("CUSTOMER", "verified");
        staff = person("STAFF", "pending");
        savings = open(customer, "Savings");
        current = open(customer, "Current");
    }

    @Test
    void attemptsAreLimitedPerMinute() {
        for (int i = 0; i < 15; i++) assertFalse(identity.limited());
        assertTrue(identity.limited());
        assertTrue(limiter.allow("sign-in", 15, "203.0.113.7")); // Someone else is not affected
        assertEquals(Limiter.network("2001:db8:1:2::5"), Limiter.network("2001:db8:1:2:9:9:9:9"));
        assertNotEquals(Limiter.network("2001:db8:1:2::5"), Limiter.network("2001:db8:1:3::5"));
    }

    @Test
    void hostDatabaseAddressesAreConverted() {
        var settings = BankApplication.datasource("postgres://me:p%40ss+1@db.example.test/bank?sslmode=require");
        assertEquals("jdbc:postgresql://db.example.test:5432/bank?sslmode=require&currentSchema=aroha_phase1", settings.get("spring.datasource.url"));
        assertEquals("p@ss+1", settings.get("spring.datasource.password"));
    }

    static BankCommand command(UUID key, String action, String source, String target, String amount, UUID ref, String code, String name) {
        return new BankCommand(key, action, source, target, amount, ref, code, name, action.equals("Loan") ? "3" : null, null, null);
    }

    UUID person(String role, String kycStatus) throws Exception {
        UUID id = UUID.randomUUID();
        db.update("insert into customer(id,display_name,kyc_status) values(?,?,?)", id, "Test", kycStatus);
        db.update("insert into identity_login(customer_id,login,password_hash,otp_secret,last_step,role) values(?,?,'unused',?,0,?)",
            id, id.toString(), factor.protect(secret, id, true), role);
        return id;
    }

    String open(UUID owner, String kind) throws Exception {
        send(owner, "Open", null, kind, null, null, null);
        String number = db.queryForObject("select account_number from account where customer_id=? and kind=? and status='pending'", String.class, owner, kind);
        send(staff, "Activate", number, null, null, null, null);
        return number;
    }

    /** Sends one command and returns its request ID. */
    UUID send(UUID user, String action, String source, String target, String amount, UUID ref, String code) throws Exception {
        UUID key = UUID.randomUUID();
        var result = bank.command(user::toString, command(key, action, source, target, amount, ref, code, null));
        assertNull(result.get("error"));
        return key;
    }

    UUID request(String action, String amount) throws Exception { return send(customer, action, savings, null, amount, null, null); }
    void staffDecision(String action, UUID ref) throws Exception { send(staff, action, null, null, null, ref, null); }
    void product(String action, UUID ref) throws Exception { send(customer, action, savings, null, null, ref, null); }
    void fund(String amount) throws Exception { staffDecision("Approve", request("Deposit", amount)); }
    void refused(org.junit.jupiter.api.function.Executable action) { assertThrows(Invalid.class, action); }
    void passDays(UUID ref, int days) { db.update("update instruction set due=due-? where id=?", days, ref); }

    /** Current code, with the replay marker cleared so one test can use several. */
    String freshCode() throws Exception {
        db.update("update identity_login set last_step=0 where customer_id=?", customer);
        return Factor.code(secret, Instant.now().getEpochSecond() / 30);
    }

    void balance(String expected, String account) {
        assertEquals(0, new BigDecimal(expected).compareTo(ledger.balance(account)), () -> "Balance was " + ledger.balance(account));
    }

    @Test
    void depositCountsOnlyAfterOneApproval() throws Exception {
        UUID deposit = request("Deposit", "1000.50");
        balance("0", savings);
        staffDecision("Approve", deposit);
        balance("1000.50", savings);
        refused(() -> staffDecision("Approve", deposit));
        balance("1000.50", savings);
        UUID declined = request("Deposit", "5");
        staffDecision("Decline", declined);
        balance("1000.50", savings);
    }

    @Test
    void repeatedRequestIdIsRejected() throws Exception {
        fund("100");
        var command = command(UUID.randomUUID(), "FD", savings, null, "10", null, null, null);
        bank.command(customer::toString, command);
        refused(() -> bank.command(customer::toString, command));
        balance("90", savings);
    }

    @Test
    void invalidAmountsAreRejected() {
        for (String amount : List.of("0", "-5", "1.001", "1000000.01", "1e3", "abc", ""))
            refused(() -> request("Deposit", amount));
    }

    @Test
    void transferNeedsAnUnusedCodeAndEnoughMoney() throws Exception {
        fund("1000");
        String code = freshCode();
        send(customer, "Transfer", savings, current, "400.25", null, code);
        balance("599.75", savings);
        balance("400.25", current);
        var replay = bank.command(customer::toString, command(UUID.randomUUID(), "Transfer", savings, current, "1", null, code, null));
        assertNotNull(replay.get("error"));
        String next = freshCode();
        refused(() -> send(customer, "Transfer", savings, current, "600", null, next));
        balance("599.75", savings);
        balance("400.25", current);
    }

    @Test
    void transferReachesAnotherCustomerButCannotSpendTheirMoney() throws Exception {
        fund("100");
        UUID other = person("CUSTOMER", "verified");
        String theirs = open(other, "Savings");
        send(customer, "Transfer", savings, theirs, "40", null, freshCode());
        balance("60", savings);
        balance("40", theirs);
        refused(() -> send(customer, "FD", theirs, null, "10", null, null));
        balance("40", theirs);
    }

    @Test
    void pendingWithdrawalsHoldMoney() throws Exception {
        fund("100");
        UUID first = send(customer, "Withdrawal", savings, null, "80", null, freshCode());
        balance("100", savings);
        assertEquals(0, new BigDecimal("20").compareTo(ledger.available(savings)));
        String code = freshCode();
        refused(() -> send(customer, "Withdrawal", savings, null, "30", null, code));
        refused(() -> request("FD", "30"));
        staffDecision("Decline", first);
        assertEquals(0, new BigDecimal("100").compareTo(ledger.available(savings)));
        UUID second = send(customer, "Withdrawal", savings, null, "100", null, freshCode());
        staffDecision("Approve", second);
        balance("0", savings);
    }

    @Test
    void simultaneousRequestsCannotOverspend() throws Exception {
        fund("1000");
        int attempts = 6;
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(attempts);
        try {
            var results = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < attempts; i++) results.add(pool.submit(() -> {
                start.await();
                try { request("FD", "300"); return true; } catch (Invalid e) { return false; }
            }));
            start.countDown();
            int accepted = 0;
            for (var result : results) if (result.get(30, TimeUnit.SECONDS)) accepted++;
            assertEquals(3, accepted);
        } finally { pool.shutdownNow(); }
        balance("100", savings);
    }

    @Test
    void fixedDepositPaysOutOnceAtMaturity() throws Exception {
        fund("500");
        UUID fd = request("FD", "200");
        balance("300", savings);
        refused(() -> product("Collect", fd));
        passDays(fd, 90);
        product("Collect", fd);
        balance("503.21", savings); // 200 at 6.5% for 90 days earns 3.21
        refused(() -> product("Collect", fd));
    }

    @Test
    void recurringDepositFollowsItsSchedule() throws Exception {
        fund("300");
        UUID rd = request("RD", "100");
        refused(() -> product("Installment", rd));
        passDays(rd, 30);
        product("Installment", rd);
        refused(() -> product("Installment", rd));
        passDays(rd, 30);
        product("Installment", rd);
        balance("0", savings);
        refused(() -> product("Collect", rd));
        passDays(rd, 30);
        product("Collect", rd);
        balance("302.96", savings); // 100 at 6% for 90 + 60 + 30 days earns 2.96
    }

    @Test
    void loanIsPaidOutAndRepaidOnce() throws Exception {
        UUID loan = request("Loan", "1000");
        balance("0", savings);
        staffDecision("Approve", loan);
        balance("1000", savings);
        product("Repay", loan);
        balance("0", savings);
        refused(() -> product("Repay", loan));
    }

    @Test
    void loansFromBeforeEmisStillRepayInOnePayment() throws Exception {
        UUID loan = request("Loan", "1000");
        db.update("update instruction set term=null where id=?", loan);
        staffDecision("Approve", loan);
        passDays(loan, 30);
        refused(() -> product("Repay", loan)); // Principal is covered, interest is not
        fund("10");
        product("Repay", loan);
        balance("1.78", savings); // 1000 at 10% for 30 days costs 8.22
    }

    @Test
    void productsOpenedBeforeInterestKeepTheirTerms() throws Exception {
        fund("500");
        UUID fd = request("FD", "200");
        db.update("update instruction set rate=0 where id=?", fd);
        passDays(fd, 90);
        product("Collect", fd);
        balance("500", savings);
    }

    void payee(UUID owner, String action, String name, String target, UUID ref) throws Exception {
        bank.command(owner::toString, command(UUID.randomUUID(), action, null, target, null, ref, null, name));
    }

    @Test
    void payeesArePrivateAndChecked() throws Exception {
        UUID other = person("CUSTOMER", "verified");
        String theirs = open(other, "Savings");
        refused(() -> payee(customer, "Save payee", "Me", current, null));
        refused(() -> payee(customer, "Save payee", "Nobody", "999999999999", null));
        refused(() -> payee(customer, "Save payee", "<b>", theirs, null));
        payee(customer, "Save payee", "Ravi", theirs, null);
        refused(() -> payee(customer, "Save payee", "Again", theirs, null));
        UUID saved = db.queryForObject("select id from payee where owner=?", UUID.class, customer);
        refused(() -> payee(other, "Remove payee", null, null, saved));
        payee(customer, "Remove payee", null, null, saved);
        assertEquals(0, db.queryForObject("select count(*) from payee where owner=?", Integer.class, customer));
    }

    @Test
    void frozenAndFundedAccountsAreProtected() throws Exception {
        fund("50");
        refused(() -> send(staff, "Close", savings, null, null, null, null));
        send(staff, "Freeze", savings, null, null, null, null);
        refused(() -> request("FD", "10"));
        send(staff, "Unfreeze", savings, null, null, null, null);
        send(staff, "Close", current, null, null, null, null);
        assertEquals("closed", db.queryForObject("select status from account where account_number=?", String.class, current));
    }

    @Test
    void customersCannotActAsStaffOrSkipVerification() throws Exception {
        UUID deposit = request("Deposit", "10");
        refused(() -> send(customer, "Approve", savings, null, null, deposit, null));
        UUID unverified = person("CUSTOMER", "pending");
        refused(() -> send(unverified, "Open", null, "Savings", null, null, null));
    }

    @Test
    void journalBalancesAndCannotBeChanged() throws Exception {
        fund("10");
        assertThrows(DataAccessException.class, () -> db.update("update journal set amount=1"));
        assertThrows(DataAccessException.class, () -> db.update("delete from journal"));
        assertEquals(0, db.queryForObject("select sum(delta) from posting", BigDecimal.class).signum());
    }

    @Test
    void returnedProfilesDoNotCountAsFailedSignIns() throws Exception {
        UUID applicant = person("CUSTOMER", "pending");
        for (int i = 0; i < 5; i++) {
            assertEquals("true", kyc.submit(applicant::toString,
                new Kyc.Form("Ananya Rao", "1998-10-20", "12 Sample Road", "560001", "Demo passport", true)).get("ok"));
            UUID id = db.queryForObject("select id from kyc_case where customer_id=? and state='pending'", UUID.class, applicant);
            assertEquals("true", kyc.decide(staff::toString, new Kyc.Decision(id, "rejected", "Check the address")).get("ok"));
        }
        assertFalse(identity.blocked(applicant));
        for (int i = 0; i < 5; i++) identity.audit(applicant, "Password rejected");
        assertTrue(identity.blocked(applicant));
    }

    @Test
    void authenticatorCodesAllowOnlyTheCurrentAndPreviousStep() throws Exception {
        // RFC 6238 test vector: 59 seconds, SHA1, last six digits of 94287082.
        byte[] key = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        assertEquals("287082", Factor.code(key, 1));
        assertEquals(1, Factor.match(key, "287082", 1));
        assertEquals(1, Factor.match(key, "287082", 2));
        assertEquals(-1, Factor.match(key, "287082", 3));
        assertEquals(-1, Factor.match(key, "287082", 0));
        assertEquals(-1, Factor.match(key, null, 1));
    }

    void closeDays(int days) {
        for (int i = 0; i < days; i++) endOfDay.run(null, 1);
        for (var row : ledger.reconcile()) assertEquals(true, row.get("ok"), row::toString);
    }

    LocalDate today() { return ledger.today(); }

    boolean told(UUID person, String text) {
        return db.queryForObject("select count(*)>0 from notice where owner=? and message like ?", Boolean.class, person, "%" + text + "%");
    }

    @Test
    void emisFollowTheStandardFormula() throws Exception {
        assertEquals(new BigDecimal("8791.59"), Loans.emi(new BigDecimal("100000"), new BigDecimal("10"), 12));
        UUID loan = request("Loan", "10000");
        staffDecision("Approve", loan);
        var plan = db.queryForList("select * from loan_installment where loan=? order by no", loan);
        assertEquals(3, plan.size());
        assertEquals(new BigDecimal("83.33"), plan.getFirst().get("interest"));
        assertEquals(0, new BigDecimal("10000").compareTo(db.queryForObject("select sum(principal) from loan_installment where loan=?", BigDecimal.class, loan)));
        for (String term : List.of("0", "5", "", "x"))
            refused(() -> bank.command(customer::toString, new BankCommand(UUID.randomUUID(), "Loan", savings, null, "5000", null, null, null, term, null, null)));
        refused(() -> request("Loan", "999"));
    }

    @Test
    void endOfDayCollectsEmisUntilTheLoanIsClosed() throws Exception {
        fund("500");
        UUID loan = request("Loan", "10000");
        staffDecision("Approve", loan);
        closeDays(93);
        assertEquals("settled", db.queryForObject("select state from instruction where id=?", String.class, loan));
        assertTrue(told(customer, "Loan EMI 3"));
        BigDecimal interest = db.queryForObject("select sum(interest) from loan_installment where loan=?", BigDecimal.class, loan);
        BigDecimal savingsInterest = db.queryForObject("select coalesce(sum(amount),0) from instruction where owner=? and operation='Interest'", BigDecimal.class, customer);
        balance(new BigDecimal("500").subtract(interest).add(savingsInterest).toPlainString(), savings);
    }

    @Test
    void missedEmisGetOneLateFeeAndCanBePaidLater() throws Exception {
        UUID loan = request("Loan", "9000");
        staffDecision("Approve", loan);
        send(customer, "Withdrawal", savings, null, "9000", null, freshCode());
        LocalDate due = today().plusMonths(1);
        while (today().isBefore(due.plusDays(3))) closeDays(1);
        assertEquals(new BigDecimal("100.00"), db.queryForObject("select fee from loan_installment where loan=? and no=1", BigDecimal.class, loan));
        assertTrue(told(customer, "late fee"));
        refused(() -> product("Pay EMI", loan));
        db.update("update instruction set state='declined' where owner=? and operation='Withdrawal'", customer);
        product("Pay EMI", loan);
        assertNotNull(db.queryForObject("select paid from loan_installment where loan=? and no=1", LocalDate.class, loan));
        assertTrue(ledger.exists("select 1 from journal where ref=? and memo='Late fee'", loan));
    }

    @Test
    void closingALoanEarlyChargesOnlyTheDaysUsed() throws Exception {
        UUID loan = request("Loan", "10000");
        staffDecision("Approve", loan);
        fund("100");
        closeDays(10);
        product("Repay", loan);
        BigDecimal interest = db.queryForObject("select amount from journal where ref=? and memo='Loan interest'", BigDecimal.class, loan);
        assertEquals(new BigDecimal("27.40"), interest); // 10000 at 10% for 10 days
        closeDays(1);
    }

    @Test
    void endOfDayHandlesDepositsWithoutTheCustomer() throws Exception {
        fund("1000");
        UUID fd = request("FD", "200"), rd = request("RD", "100");
        closeDays(90);
        assertEquals(2, db.queryForObject("select count(*) from instruction where id in (?,?) and state='settled'", Integer.class, fd, rd));
        assertTrue(told(customer, "fixed deposit matured"));
        assertTrue(told(customer, "Savings interest"));
        assertTrue(ledger.balance(savings).compareTo(new BigDecimal("1006.17")) > 0);
    }

    @Test
    void savingsInterestIsPaidOnceAtMonthEnd() throws Exception {
        while (today().getDayOfMonth() != 1) closeDays(1);
        fund("36500"); // Earns exactly 3.00 a day at 3%
        int days = today().lengthOfMonth();
        closeDays(days - 1);
        balance("36500", savings);
        closeDays(1);
        balance(String.valueOf(36500 + 3 * days), savings);
        closeDays(1);
        balance(String.valueOf(36500 + 3 * days), savings);
    }

    @Test
    void reversalsNeedTwoPeopleAndPostTheOppositeEntry() throws Exception {
        UUID admin = person("ADMIN", "pending"), other = person("CUSTOMER", "verified");
        String theirs = open(other, "Savings");
        fund("1000");
        UUID transfer = send(customer, "Transfer", savings, theirs, "400", null, freshCode());
        refused(() -> bank.command(staff::toString, command(UUID.randomUUID(), "Reverse", null, null, null, transfer, null, "x")));
        UUID reversal = UUID.randomUUID();
        bank.command(staff::toString, command(reversal, "Reverse", null, null, null, transfer, null, "Sent to the wrong person"));
        refused(() -> bank.command(staff::toString, command(UUID.randomUUID(), "Reverse", null, null, null, transfer, null, "Trying twice")));
        refused(() -> staffDecision("Approve", reversal));
        balance("600", savings);
        send(admin, "Approve reversal", null, null, null, reversal, null);
        balance("1000", savings);
        balance("0", theirs);
        assertEquals(2, db.queryForObject("select count(*) from journal where ref in (?,?)", Integer.class, transfer, reversal));
        assertEquals("reversed", db.queryForObject("select state from instruction where id=?", String.class, transfer));
        assertTrue(told(other, "reversed"));
        refused(() -> send(admin, "Approve reversal", null, null, null, reversal, null));
    }

    @Test
    void reversalCannotOverdrawAndCanBeDeclined() throws Exception {
        UUID admin = person("ADMIN", "pending");
        UUID deposit = request("Deposit", "500");
        staffDecision("Approve", deposit);
        request("FD", "400");
        UUID reversal = UUID.randomUUID();
        bank.command(staff::toString, command(reversal, "Reverse", null, null, null, deposit, null, "Cash was miscounted"));
        refused(() -> send(admin, "Approve reversal", null, null, null, reversal, null));
        send(admin, "Decline reversal", null, null, null, reversal, null);
        balance("100", savings);
        assertEquals("approved", db.queryForObject("select state from instruction where id=?", String.class, deposit));
    }

    @Test
    void newRecipientsAndDailyTotalsAreLimited() throws Exception {
        UUID other = person("CUSTOMER", "verified");
        String theirs = open(other, "Savings");
        fund("400000");
        send(customer, "Transfer", savings, theirs, "6000", null, freshCode());
        String a = freshCode();
        refused(() -> send(customer, "Transfer", savings, theirs, "4000.01", null, a));
        payee(customer, "Save payee", "Ravi", theirs, null);
        String b = freshCode();
        refused(() -> send(customer, "Transfer", savings, theirs, "20000", null, b));
        closeDays(1);
        for (int i = 0; i < 4; i++) send(customer, "Transfer", savings, theirs, "49999", null, freshCode());
        String c = freshCode();
        refused(() -> send(customer, "Transfer", savings, theirs, "5", null, c));
        send(customer, "Transfer", savings, current, "100000", null, freshCode()); // Own accounts are exempt
        closeDays(1);
    }

    @Test
    void largeTransfersHoldMoneyUntilStaffApprove() throws Exception {
        UUID other = person("CUSTOMER", "verified");
        String theirs = open(other, "Savings");
        fund("100000");
        payee(customer, "Save payee", "Ravi", theirs, null);
        closeDays(1);
        UUID transfer = send(customer, "Transfer", savings, theirs, "60000", null, freshCode());
        balance("0", theirs);
        assertEquals(0, new BigDecimal("40000").compareTo(ledger.available(savings)));
        staffDecision("Approve", transfer);
        balance("60000", theirs);
        balance("40000", savings);
        assertTrue(told(other, "You received ₹60,000.00"));
    }

    void schedule(String target, String amount, LocalDate start, String every, int times) throws Exception {
        var result = bank.command(customer::toString, new BankCommand(UUID.randomUUID(), "Schedule payment", savings, target, amount, null,
            freshCode(), null, String.valueOf(times), start.toString(), every));
        assertNull(result.get("error"));
    }

    @Test
    void scheduledPaymentsRunOnTheirDatesAndReportFailures() throws Exception {
        UUID other = person("CUSTOMER", "verified");
        String theirs = open(other, "Savings");
        fund("250");
        refused(() -> schedule(theirs, "100", today().plusDays(2), "Week", 3)); // Not a trusted payee yet
        payee(customer, "Save payee", "Ravi", theirs, null);
        closeDays(1);
        refused(() -> schedule(theirs, "100", today(), "Week", 3));
        schedule(theirs, "100", today().plusDays(1), "Week", 3);
        refused(() -> send(staff, "Close", savings, null, null, null, null));
        closeDays(1);
        balance("100", theirs);
        closeDays(14);
        assertEquals("finished", db.queryForObject("select state from schedule where owner=?", String.class, customer));
        assertEquals(2, db.queryForObject("select count(*) from instruction where owner=? and schedule is not null", Integer.class, customer));
        assertTrue(told(customer, "was not sent. There was not enough available money."));
    }

    @Test
    void onlyAdministratorsCloseTheDay() throws Exception {
        LocalDate before = today();
        for (UUID person : List.of(customer, staff))
            refused(() -> bank.command(person::toString, new BankCommand(UUID.randomUUID(), "End of day", null, null, null, null, null, null, "1", null, null)));
        assertEquals(before, today());
        UUID admin = person("ADMIN", "pending");
        bank.command(admin::toString, new BankCommand(UUID.randomUUID(), "End of day", null, null, null, null, null, null, "30", null, null));
        assertEquals(before.plusDays(30), today());
        assertEquals(30, db.queryForObject("select count(*) from day_close where closed_by=? and balanced", Integer.class, admin));
    }
}
