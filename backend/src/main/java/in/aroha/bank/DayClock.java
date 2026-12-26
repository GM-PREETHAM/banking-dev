package in.aroha.bank;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Closes any days that passed while the app was off, then checks every hour. */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "aroha.eod.automatic", havingValue = "true", matchIfMissing = true)
class DayClock {
    private final EndOfDay endOfDay;

    DayClock(EndOfDay endOfDay) {
        this.endOfDay = endOfDay;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 5 * * * *")
    void catchUp() {
        while (endOfDay.closeIfBehind()) { /* One day per transaction */ }
    }
}
