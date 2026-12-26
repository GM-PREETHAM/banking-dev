package in.aroha.bank;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Each test enrolls its own customer and staff member in the aroha_test schema. */
@SpringBootTest
@ActiveProfiles("test")
class BankRulesTests {
    @Autowired Bank bank;
    @Autowired Ledger ledger;
    @Autowired Identity identity;
    @Autowired Kyc kyc;
    @Autowired Factor factor;
    @Autowired JdbcTemplate db;

    UUID customer, staff;
    byte[] secret;
    String savings, current;

    @BeforeEach
    void setUp() throws Exception {
        secret = factor.random(20);
        customer = person("CUSTOMER", "verified");
        staff = person("STAFF", "pending");
        savings = open(customer, "Savings");
        current = open(customer, "Current");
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
        var result = bank.command(user::toString, new BankCommand(key, action, source, target, amount, ref, code, null));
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
        var command = new BankCommand(UUID.randomUUID(), "FD", savings, null, "10", null, null, null);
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
        var replay = bank.command(customer::toString, new BankCommand(UUID.randomUUID(), "Transfer", savings, current, "1", null, code, null));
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
    void withdrawalFundsAreCheckedAgainAtApproval() throws Exception {
        fund("100");
        UUID first = send(customer, "Withdrawal", savings, null, "80", null, freshCode());
        UUID second = send(customer, "Withdrawal", savings, null, "80", null, freshCode());
        staffDecision("Approve", first);
        refused(() -> staffDecision("Approve", second));
        balance("20", savings);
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
    void loanInterestGrowsWithDaysHeld() throws Exception {
        UUID loan = request("Loan", "1000");
        staffDecision("Approve", loan);
        passDays(loan, 30);
        refused(() -> product("Repay", loan)); // Principal is covered, interest is not
        balance("1000", savings);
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
        bank.command(owner::toString, new BankCommand(UUID.randomUUID(), action, null, target, null, ref, null, name));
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
}
