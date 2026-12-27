package in.aroha.bank;

import java.util.Objects;
import java.util.UUID;

/**
 * One change requested by a customer, staff member or administrator. The key makes repeats detectable.
 * Name carries a payee name or a reversal reason. Term is loan months, a number of payments or days to close.
 */
record BankCommand(UUID key, String action, String source, String target, String amount, UUID ref, String code,
        String name, String term, String start, String every, String pin, String note, String mode, String ifsc, LoanDesk.Form loan) {
    BankCommand {
        action = Objects.toString(action, "");
        source = Objects.toString(source, "");
        target = Objects.toString(target, "").strip();
        amount = Objects.toString(amount, "");
        name = Objects.toString(name, "").strip();
        term = Objects.toString(term, "").strip();
        start = Objects.toString(start, "").strip();
        every = Objects.toString(every, "");
        note = Objects.toString(note, "").strip();
        mode = Objects.toString(mode, "");
        ifsc = Objects.toString(ifsc, "").strip().toUpperCase(java.util.Locale.ROOT);
    }

    /** The term as a whole number, or -1 when it is missing or not a number. */
    int termNumber() {
        return term.matches("[0-9]{1,3}") ? Integer.parseInt(term) : -1;
    }
}
