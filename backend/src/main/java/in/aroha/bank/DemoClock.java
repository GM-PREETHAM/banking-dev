package in.aroha.bank;

import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Resets the public demo when it is due, including after the host has put the app to sleep. */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "aroha.demo", havingValue = "true")
class DemoClock {
    private final DemoData data;

    DemoClock(DemoData data) {
        this.data = data;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 */10 * * * *")
    void check() throws Exception {
        if (data.resetIfDue()) LoggerFactory.getLogger(DemoClock.class).info("Demo data was reset");
    }
}
