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
        var paid = bank.command(CUSTOMER::toString, new BankCommand(UUID.randomUUID(), "Transfer", "410000000001", "410000000003", "500", null, null, null, null, null, null));
        assertNull(paid.get("error"));
        bank.command(ADMIN::toString, new BankCommand(UUID.randomUUID(), "End of day", null, null, null, null, null, null, "30", null, null));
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
}
