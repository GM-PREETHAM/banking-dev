package in.aroha.bank;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;

/** The public demo, in its own schema. */
@SpringBootTest(properties = {"aroha.demo=true", "aroha.owner-code=owner-code-for-tests-only",
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:15432/banking?currentSchema=aroha_demo_test",
    "spring.flyway.schemas=aroha_demo_test", "spring.flyway.default-schema=aroha_demo_test"})
@ActiveProfiles("test")
@Import(CleanSchema.class)
class DemoTests {
    static final UUID CUSTOMER = DemoMode.SHARED.get("CUSTOMER"), STAFF = DemoMode.SHARED.get("STAFF"), ADMIN = DemoMode.SHARED.get("ADMIN");
    @Autowired DemoData data;
    @Autowired Bank bank;
    @Autowired Ledger ledger;
    @Autowired Identity identity;
    @Autowired Limiter limiter;
    @Autowired JdbcTemplate db;
    @Autowired VisitorSignIn door;
    @Autowired Kyc kyc;

    @BeforeEach
    void setUp() throws Exception {
        limiter.clear();
        data.reset();
    }

    int count(String sql, Object... args) { return db.queryForObject("select count(*) from " + sql, Integer.class, args); }

    void balanced() {
        for (var row : ledger.reconcile()) assertEquals(true, row.get("ok"), row::toString);
    }

    @Test
    void sampleDataIsCompleteAndBalances() {
        balanced();
        assertEquals(db.queryForObject("select current_date", LocalDate.class), ledger.today());
        assertEquals(1, count("loan_installment where paid is not null"));
        assertEquals(5, count("instruction where schedule is not null"));
        assertTrue(count("instruction where operation='Interest'") >= 4);
        assertEquals(0, count("notice where message like '%not sent%' or message like '%could not%'"));
        assertEquals(3, count("instruction where state='pending'"));
        assertEquals(1, count("kyc_case where state='pending'"));
        assertEquals(1, count("account where status='pending'"));
    }

    @Test
    void visitorsPayWithoutACodeAndCanCloseAMonth() throws Exception {
        var paid = bank.command(CUSTOMER::toString, new BankCommand(UUID.randomUUID(), "Transfer", "410000000001", "410000000003", "500", null, null, null, null, null, null, null, null, null, null, null));
        assertNull(paid.get("error"));
        bank.command(ADMIN::toString, new BankCommand(UUID.randomUUID(), "End of day", null, null, null, null, null, null, "30", null, null, null, null, null, null, null));
        balanced();
        assertEquals(2, count("loan_installment where paid is not null"));
        assertEquals(1, count("instruction where operation='RD' and state='settled'"));
    }

    @Test
    void resetRemovesVisitorsButKeepsTheOwner() throws Exception {
        UUID owner = UUID.randomUUID(), visitor = UUID.randomUUID();
        for (UUID id : new UUID[] {owner, visitor}) {
            db.update("insert into customer(id,display_name) values(?,'Someone')", id);
            db.update("insert into identity_login(customer_id,login,password_hash,otp_secret,last_step,role) values(?,?,'!','',0,?)",
                id, id.toString(), id == owner ? "ADMIN" : "CUSTOMER");
        }
        db.update("insert into bank_command(id,actor,action) values(gen_random_uuid(),?,'End of day')", owner);
        data.reset();
        assertEquals(1, count("identity_login where customer_id=?", owner));
        assertEquals(0, count("customer where id=?", visitor));
        assertEquals(0, count("access_invite"), "The owner code works once");
        db.update("delete from identity_login where customer_id=?", owner);
        data.reset();
        assertEquals(1, count("access_invite where role='ADMIN'"));
    }

    @Test
    void resetsOnceADay() throws Exception {
        assertFalse(data.resetIfDue());
        db.update("update demo_reset set done=now()-interval '25 hours'");
        assertTrue(data.resetIfDue());
        assertFalse(data.resetIfDue());
    }

    @Test
    void otherDatabasesAreNeverCleared() {
        db.update("delete from demo_reset");
        assertThrows(IllegalStateException.class, () -> data.reset());
        assertTrue(count("journal") > 0);
        db.update("insert into demo_reset default values");
        assertThrows(IllegalStateException.class, () -> new DemoData(db, new DemoMode(false), ledger, null, null, "").reset());
    }

    @Test
    void sharedAccountsCannotBeTakenOver() throws Exception {
        assertNotNull(identity.replace(new Identity.Check("000000"), CUSTOMER::toString).get("error"));
        var profile = identity.profile(STAFF::toString, new MockHttpServletRequest().getSession());
        assertEquals(java.util.List.of(), profile.get("devices"));
        var request = new MockHttpServletRequest("POST", "/api/login");
        request.setServletPath("/api/login");
        assertNotNull(identity.start(new Identity.Input("demo-admin", "a-long-enough-password", null), request, null).get("error"));
        request.setServletPath("/api/register");
        assertTrue(identity.start(new Identity.Input("newcomer", "a-long-enough-password", " "), request, null).get("error").contains("closed"));
    }

    /** Opens or switches to an account the way the website does, and returns who is now signed in. */
    UUID enter(UUID from, String role, String name, String pin) throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/demo");
        java.security.Principal user = from == null ? null : from::toString;
        door.enter(new VisitorSignIn.Choice(role, name, pin), user, request, new org.springframework.mock.web.MockHttpServletResponse());
        var context = (org.springframework.security.core.context.SecurityContext) request.getSession().getAttribute("SPRING_SECURITY_CONTEXT");
        return UUID.fromString(context.getAuthentication().getName());
    }

    UUID visitor(String name) throws Exception { limiter.clear(); return enter(null, "OPEN", name, "482915"); }
    String savings(UUID id) { return db.queryForObject("select account_number from account where customer_id=? and kind='Savings'", String.class, id); }
    String payId(UUID id) { return db.queryForObject("select pay_id from customer where id=?", String.class, id); }

    java.util.Map<String, String> send(UUID who, UUID key, String action, String source, String target, String amount, UUID ref, String pin, String reason) throws Exception {
        return bank.command(who::toString, new BankCommand(key, action, source, target, amount, ref, null, reason, action.equals("End of day") ? "1" : null, null, null, pin, null, null, null, null));
    }

    @Test
    void twoVisitorsCanPayEachOther() throws Exception {
        UUID asha = visitor("Asha Rao"), vikram = visitor("Vikram");
        assertEquals("Vikram", bank.who(asha::toString, payId(vikram) + "@AROHA").get("name"));
        assertNotNull(send(asha, UUID.randomUUID(), "Pay", savings(asha), payId(vikram), "500", null, "111222", null).get("error"));
        assertNull(send(asha, UUID.randomUUID(), "Pay", savings(asha), payId(vikram), "500", null, "482915", null).get("error"));
        assertEquals(0, ledger.balance(savings(vikram)).compareTo(new java.math.BigDecimal("100500")));
        assertEquals(1, count("notice where owner=? and message like 'You received ₹500.00 from Asha Rao%'", vikram));
        balanced();
    }

    @Test
    void visitorsStaffOnlyReachTheirOwnCustomer() throws Exception {
        UUID asha = visitor("Asha"), vikram = visitor("Vikram");
        UUID staff = enter(asha, "STAFF", null, null), admin = enter(staff, "ADMIN", null, null);
        assertEquals(asha, enter(admin, "CUSTOMER", null, null));
        assertThrows(Invalid.class, () -> send(staff, UUID.randomUUID(), "Freeze", savings(vikram), null, null, null, null, null));
        assertThrows(Invalid.class, () -> send(STAFF, UUID.randomUUID(), "Freeze", savings(vikram), null, null, null, null, null));
        assertThrows(Invalid.class, () -> send(staff, UUID.randomUUID(), "Freeze", "410000000001", null, null, null, null, null));
        assertEquals(2, ((java.util.List<?>) bank.view(staff::toString).get("accounts")).size());
        assertEquals(5, ((java.util.List<?>) bank.view(STAFF::toString).get("accounts")).size());
        assertEquals(0, kyc.queue(staff::toString).size());
        assertEquals(1, kyc.queue(STAFF::toString).size());

        UUID sent = UUID.randomUUID();
        assertNull(send(asha, sent, "Pay", savings(asha), payId(vikram), "900", null, "482915", null).get("error"));
        assertThrows(Invalid.class, () -> send(staff, UUID.randomUUID(), "Reverse", null, null, null, sent, null, "I want it back"));
        UUID foreign = db.queryForObject("select id from instruction where operation='Reversal' and state='pending'", UUID.class);
        assertThrows(Invalid.class, () -> send(admin, UUID.randomUUID(), "Approve reversal", null, null, null, foreign, null, null));
        assertThrows(Invalid.class, () -> { for (int i = 0; i < 70; i++) { limiter.clear(); send(admin, UUID.randomUUID(), "End of day", null, null, null, null, null, null); } });
        balanced();
    }

    @Test
    void visitorsAreClearedAndCannotSkipThePin() throws Exception {
        assertThrows(Invalid.class, () -> enter(null, "OPEN", "Asha", "123456"));
        assertThrows(Invalid.class, () -> enter(null, "OPEN", "<b>", "482915"));
        UUID asha = visitor("Asha");
        enter(asha, "STAFF", null, null);
        assertNotNull(send(asha, UUID.randomUUID(), "Withdrawal", savings(asha), null, "500", null, null, null).get("error"));
        assertNotNull(identity.replace(new Identity.Check("000000"), asha::toString).get("error"));
        data.reset();
        assertEquals(0, count("customer where tenant is not null"));
        assertEquals(0, count("identity_login where customer_id=?", asha));
    }
}
