package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Bill payments and recharges to a fixed list of invented billers. */
@Component
class Bills {
    static final Map<String, List<String>> BILLERS = new TreeMap<>(Map.of(
        "Mobile recharge", List.of("Airwave Mobile", "BlueTel"),
        "Electricity", List.of("City Power", "Southern Grid"),
        "Broadband", List.of("FibreNest", "QuickNet"),
        "Water", List.of("Metro Water"),
        "Gas", List.of("HomeGas"),
        "DTH", List.of("SkyView TV")));
    private static final BigDecimal MAXIMUM = BigDecimal.valueOf(50000);
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final Limits limits;
    private final Payments payments;

    Bills(JdbcTemplate db, Ledger ledger, Limits limits, Payments payments) {
        this.db = db;
        this.ledger = ledger;
        this.limits = limits;
        this.payments = payments;
    }

    boolean pay(UUID owner, BankCommand c) throws Exception {
        check(BILLERS.getOrDefault(c.mode(), List.of()).contains(c.name()), "Choose a biller.");
        check(c.target().matches("[A-Za-z0-9-]{6,20}"), "Enter a customer or mobile number of 6 to 20 characters.");
        BigDecimal amount = Payments.amount(c.amount(), MAXIMUM);
        if (!payments.authorised(owner, c, true)) return false;
        String problem = limits.problem(owner, "Bill", null, amount);
        check(problem == null, problem);
        db.update("insert into instruction(id,owner,operation,source,target,amount,state,channel) values(?,?,'Bill',?,?,?,'approved',?)",
            c.key(), owner, c.source(), c.name() + " · " + c.target(), amount, c.mode());
        ledger.post(c.key(), c.mode(), c.source(), "Billers", amount);
        payments.raiseAlerts(owner, c, amount);
        return true;
    }
}
