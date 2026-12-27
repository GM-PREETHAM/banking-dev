package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Loan applications: the products on offer and the affordability check made before staff see one. */
@Component
class LoanDesk {
    record Product(BigDecimal rate, int months, BigDecimal most) {}

    /** What the customer tells the bank about themselves. */
    record Form(String kind, String purpose, String employment, String income, String obligations) {}

    static final Map<String, Product> PRODUCTS = new LinkedHashMap<>();
    static {
        PRODUCTS.put("Personal", product("10.00", 60, 1000000));
        PRODUCTS.put("Home", product("8.60", 240, 10000000));
        PRODUCTS.put("Vehicle", product("9.40", 84, 2000000));
        PRODUCTS.put("Education", product("9.90", 120, 2000000));
        PRODUCTS.put("Business", product("13.50", 60, 2500000));
    }
    private static final Set<String> WORK = Set.of("Salaried", "Self-employed", "Business owner", "Student", "Retired");
    private static final BigDecimal INCOME = BigDecimal.valueOf(10000000), HALF = new BigDecimal("0.50");
    private final JdbcTemplate db;

    LoanDesk(JdbcTemplate db) {
        this.db = db;
    }

    private static Product product(String rate, int months, long most) {
        return new Product(new BigDecimal(rate), months, BigDecimal.valueOf(most));
    }

    /** Records an application. All loan payments together may take up to half of the customer's income. */
    void apply(UUID owner, BankCommand c) {
        Form f = c.loan();
        check(f != null && PRODUCTS.containsKey(Objects.toString(f.kind(), "")), "Choose a loan type.");
        Product p = PRODUCTS.get(f.kind());
        BigDecimal amount = Payments.amount(c.amount(), p.most());
        int months = c.termNumber();
        Loans.checkTerms(amount, months, p.months());
        String purpose = Objects.toString(f.purpose(), "").strip();
        check(purpose.length() >= 3 && purpose.length() <= 100, "Describe the purpose in 3 to 100 characters.");
        check(WORK.contains(Objects.toString(f.employment(), "")), "Choose your type of work.");
        BigDecimal income = Payments.amount(Objects.toString(f.income(), ""), INCOME);
        String other = Objects.toString(f.obligations(), "").strip();
        BigDecimal obligations = other.isEmpty() || other.matches("0+([.]0+)?") ? BigDecimal.ZERO : Payments.amount(other, INCOME);

        BigDecimal emi = Loans.emi(amount, p.rate(), months);
        BigDecimal here = db.queryForObject("""
            select coalesce(sum(due),0) from (select max(principal+interest) as due from loan_installment l join instruction i on i.id=l.loan
             where i.owner=? and i.state='approved' and l.paid is null group by l.loan) open
            """, BigDecimal.class, owner);
        BigDecimal room = income.multiply(HALF).subtract(obligations).subtract(here);
        if (emi.compareTo(room) > 0) {
            BigDecimal could = room.signum() <= 0 ? BigDecimal.ZERO
                : amount.multiply(room).divide(emi, 0, RoundingMode.DOWN).divide(BigDecimal.valueOf(1000), 0, RoundingMode.DOWN).multiply(BigDecimal.valueOf(1000));
            throw new Invalid("The EMI of " + Ledger.money(emi) + " is more than your income allows. " + (could.signum() == 0
                ? "Your loan payments already take up half of it." : "Try " + Ledger.money(could) + " or less, or a longer term."));
        }
        BigDecimal share = obligations.add(here).add(emi).multiply(BigDecimal.valueOf(100)).divide(income, 1, RoundingMode.HALF_UP);
        db.update("insert into instruction(id,owner,operation,source,amount,state,rate,term,channel) values(?,?,'Loan',?,?,'pending',?,?,?)",
            c.key(), owner, c.source(), amount, p.rate(), months, f.kind() + " loan");
        db.update("insert into loan_application(loan,kind,purpose,employment,income,obligations,emi,share) values(?,?,?,?,?,?,?,?)",
            c.key(), f.kind(), purpose, f.employment(), income, obligations.add(here), emi, share);
    }
}
