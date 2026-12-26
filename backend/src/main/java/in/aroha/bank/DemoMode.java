package in.aroha.bank;

import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Whether this is the public demo, and which accounts its visitors share. Always off on a local copy. */
@Component
class DemoMode {
    static final Map<String, UUID> SHARED = Map.of(
        "CUSTOMER", new UUID(0x4000, 0x8000000000000001L),
        "STAFF", new UUID(0x4000, 0x8000000000000002L),
        "ADMIN", new UUID(0x4000, 0x8000000000000003L));
    private final boolean online;

    DemoMode(@Value("${aroha.demo:false}") boolean online) {
        this.online = online;
    }

    boolean online() {
        return online;
    }

    /** Shared accounts have no password or authenticator, and visitors cannot change their security settings. */
    boolean shared(UUID id) {
        return online && SHARED.containsValue(id);
    }
}
