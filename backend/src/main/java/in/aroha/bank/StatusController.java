package in.aroha.bank;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class StatusController {
    private final JdbcTemplate db;
    private final DemoMode demo;

    StatusController(JdbcTemplate db, DemoMode demo) {
        this.db = db;
        this.demo = demo;
    }

    record Status(String currency, String mode, boolean online) {}

    @GetMapping("/api/status")
    Status status() {
        return new Status(db.queryForObject("select code from currency where code = 'INR'", String.class), "demo", demo.online());
    }
}
