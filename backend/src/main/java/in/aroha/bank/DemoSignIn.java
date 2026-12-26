package in.aroha.bank;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.security.Principal;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** One-click sign-in for visitors. This address does not exist on a local copy. */
@RestController
@ConditionalOnProperty(name = "aroha.demo", havingValue = "true")
class DemoSignIn {
    private final Identity identity;
    private final DemoMode mode;

    DemoSignIn(Identity identity, DemoMode mode) {
        this.identity = identity;
        this.mode = mode;
    }

    record Choice(String role) {}

    @PostMapping("/api/demo")
    Map<String, String> enter(@RequestBody Choice choice, Principal user, HttpServletRequest req, HttpServletResponse res) {
        String role = Objects.toString(choice.role(), "");
        UUID id = DemoMode.SHARED.get(role);
        if (id == null) return Map.of("error", "Choose customer, staff or admin.");
        if (user != null && !mode.shared(UUID.fromString(user.getName()))) return Map.of("error", "Sign out of your own account first.");
        if (identity.limited()) return Map.of("error", "Too many attempts. Wait a minute and try again.");
        identity.enter(id, role, Identity.browser(req), req, res);
        return Map.of("ok", "true");
    }
}
