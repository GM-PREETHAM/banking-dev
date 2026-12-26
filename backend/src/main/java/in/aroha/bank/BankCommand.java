package in.aroha.bank;

import java.util.Objects;
import java.util.UUID;

/** One change requested by a customer or staff member. The key makes repeats detectable. */
record BankCommand(UUID key, String action, String source, String target, String amount, UUID ref, String code, String name) {
    BankCommand {
        action = Objects.toString(action, "");
        source = Objects.toString(source, "");
        target = Objects.toString(target, "");
        amount = Objects.toString(amount, "");
        name = Objects.toString(name, "").strip();
    }
}
