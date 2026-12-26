package in.aroha.bank;

import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Empties the aroha_test schema before each test run. The schema name is checked so demo data can never be cleaned. */
@TestConfiguration
class CleanSchema {
    @Bean
    FlywayMigrationStrategy cleanFirst() {
        return flyway -> {
            if (!java.util.List.of(flyway.getConfiguration().getSchemas()).equals(java.util.List.of("aroha_test")))
                throw new IllegalStateException("Tests may only clean the aroha_test schema");
            flyway.clean();
            flyway.migrate();
        };
    }
}
