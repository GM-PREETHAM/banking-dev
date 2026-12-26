package in.aroha.bank;

import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Empties the test schemas before each test run. The schema name is checked so demo data can never be cleaned. */
@TestConfiguration
class CleanSchema {
    @Bean
    FlywayMigrationStrategy cleanFirst() {
        return flyway -> {
            for (String schema : flyway.getConfiguration().getSchemas())
                if (!java.util.Set.of("aroha_test", "aroha_demo_test").contains(schema)) throw new IllegalStateException("Tests may only clean test schemas");
            flyway.clean();
            flyway.migrate();
        };
    }
}
