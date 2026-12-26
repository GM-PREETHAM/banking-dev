package in.aroha.bank;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/** Simple interest on a 365-day year, rounded to the nearest paisa. */
final class Interest {
    static final int TERM_DAYS = 90;
    static final int RD_INSTALLMENTS = 3;
    /** Yearly percentages for new products. Each product keeps the rate it was opened with. */
    static final Map<String, BigDecimal> RATES = Map.of(
        "Savings", new BigDecimal("3.00"),
        "Loan", new BigDecimal("10.00"),
        "FD", new BigDecimal("6.50"),
        "RD", new BigDecimal("6.00"));

    private Interest() {}

    static BigDecimal simple(BigDecimal amount, BigDecimal rate, int days) {
        return amount.multiply(rate).multiply(BigDecimal.valueOf(days))
            .divide(BigDecimal.valueOf(36500), 2, RoundingMode.HALF_UP);
    }

    /** Loans without EMIs accrue for each day held. Deposits earn the full term on their scheduled dates. */
    static BigDecimal on(String operation, BigDecimal amount, BigDecimal rate, int daysHeld) {
        return switch (operation) {
            case "Loan" -> simple(amount, rate, Math.max(daysHeld, 0));
            case "FD" -> simple(amount, rate, TERM_DAYS);
            // Installments on days 0, 30 and 60 earn for 90, 60 and 30 days.
            case "RD" -> simple(amount, rate, 90 + 60 + 30);
            default -> BigDecimal.ZERO;
        };
    }
}
