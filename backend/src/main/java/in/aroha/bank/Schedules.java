package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Payments the customer approves once and end-of-day processing sends on their dates. */
@Component
class Schedules {
    private static final int LIMIT = 20;
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Limits limits;
    private final Payments payments;
    private final Notices notices;

    Schedules(JdbcTemplate db, Ledger ledger, Limits limits, Payments payments, Notices notices) {
        this.db = db;
        this.ledger = ledger;
        this.limits = limits;
        this.payments = payments;
        this.notices = notices;
    }

    List<Map<String, Object>> of(UUID owner) {
        return db.queryForList("""
            select id,source,target,amount,every,next_date::text as next_date,times,done from schedule where owner=? and state='active' order by next_date,created
            """, owner);
    }

    /** Returns false when the authenticator code is refused. */
    boolean create(UUID owner, BankCommand c) throws Exception {
        BigDecimal amount = Payments.amount(c.amount());
        check(Set.of("Once", "Week", "Month").contains(c.every()), "Choose how often to pay.");
        int times = c.every().equals("Once") ? 1 : c.termNumber();
        check(times >= 1 && times <= 24, "Choose 1 to 24 payments.");
        LocalDate start = date(c.start()), today = ledger.today();
        check(start.isAfter(today) && !start.isAfter(today.plusYears(1)), "Choose a first date after " + today + " and within a year.");
        if (!payments.codeAccepted(owner, c.code())) return false;

        check(!c.source().equals(c.target()) && ledger.isActive(c.target()), "Enter another active demo account.");
        check(ledger.owns(owner, c.target()) || limits.isTrustedPayee(owner, c.target()),
            "Save this payee first. You can schedule payments from the next business day.");
        check(ledger.owns(owner, c.target()) || amount.compareTo(Limits.APPROVAL_FROM) < 0,
            "Scheduled payments must be below " + Ledger.money(Limits.APPROVAL_FROM) + ".");
        check(of(owner).size() < LIMIT, "You can have up to 20 scheduled payments.");
        db.update("insert into schedule(id,owner,source,target,amount,every,starts,next_date,times) values(?,?,?,?,?,?,?,?,?)",
            c.key(), owner, c.source(), c.target(), amount, c.every(), start, start, times);
        return true;
    }

    void cancel(UUID owner, UUID id) {
        check(db.update("update schedule set state='cancelled' where id=? and owner=? and state='active'", id, owner) == 1, "Scheduled payment is unavailable.");
    }

    /** Sends the payments due today. A payment that cannot be made is skipped and the customer is told why. */
    int run() {
        int sent = 0;
        for (var s : db.queryForList("select * from schedule where state='active' and next_date<=bank_date() order by next_date,created")) {
            UUID id = (UUID) s.get("id"), owner = (UUID) s.get("owner");
            String source = (String) s.get("source"), target = (String) s.get("target"), every = (String) s.get("every");
            BigDecimal amount = (BigDecimal) s.get("amount");
            String problem = problem(owner, source, target, amount);
            if (problem == null) {
                UUID ref = UUID.randomUUID();
                db.update("""
                    insert into instruction(id,owner,operation,source,target,amount,state,schedule) values(?,?,'Transfer',?,?,?,'approved',?)
                    """, ref, owner, source, target, amount, id);
                ledger.post(ref, "Transfer", source, target, amount);
                payments.announceTransfer(owner, source, target, amount);
                notices.tell(owner, "Scheduled payment of " + Ledger.money(amount) + " was sent to account " + target + ".");
                sent++;
            } else notices.tell(owner, "Scheduled payment of " + Ledger.money(amount) + " to account " + target + " was not sent. " + problem);

            int done = ((Number) s.get("done")).intValue() + 1, times = ((Number) s.get("times")).intValue();
            LocalDate starts = ((java.sql.Date) s.get("starts")).toLocalDate();
            // Counting from the first date keeps a payment on the 31st from drifting after a short month.
            LocalDate next = every.equals("Month") ? starts.plusMonths(done) : starts.plusWeeks(done);
            db.update("update schedule set done=?,next_date=?,state=? where id=?", done, next, done == times ? "finished" : "active", id);
        }
        return sent;
    }

    private String problem(UUID owner, String source, String target, BigDecimal amount) {
        if (!ledger.isActive(source)) return "Your account is not active.";
        if (!ledger.isActive(target)) return "The recipient account is not active.";
        if (ledger.available(source).compareTo(amount) < 0) return "There was not enough available money.";
        return limits.problem(owner, "Transfer", target, amount);
    }

    private static LocalDate date(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new Invalid("Choose a valid first date.");
        }
    }
}
