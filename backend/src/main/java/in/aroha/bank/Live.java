package in.aroha.bank;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Tells a customer's open pages about new activity the moment it is saved. */
@Component
class Live {
    /** Connections end each minute, so a signed-out session cannot keep listening. The browser reconnects by itself. */
    private static final long LIFETIME = 55_000;
    private static final int PAGES = 4;
    private final Map<UUID, Set<SseEmitter>> open = new ConcurrentHashMap<>();
    private final ExecutorService sender = Executors.newVirtualThreadPerTaskExecutor();

    SseEmitter connect(UUID owner) throws IOException {
        var emitter = new SseEmitter(LIFETIME);
        var mine = open.computeIfAbsent(owner, k -> ConcurrentHashMap.newKeySet());
        if (mine.size() >= PAGES) mine.stream().findFirst().ifPresent(old -> { mine.remove(old); old.complete(); });
        mine.add(emitter);
        Runnable forget = () -> open.computeIfPresent(owner, (k, set) -> { set.remove(emitter); return set.isEmpty() ? null : set; });
        emitter.onCompletion(forget);
        emitter.onError(e -> forget.run());
        emitter.onTimeout(emitter::complete);
        emitter.send(SseEmitter.event().name("ready").data("ok").reconnectTime(1000));
        return emitter;
    }

    /** Sends after the change is committed, so the page never reads old data. */
    void push(UUID owner, String message) {
        if (!open.containsKey(owner)) return;
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send(owner, message);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                send(owner, message);
            }
        });
    }

    void close(UUID owner) {
        var mine = open.remove(owner);
        if (mine != null) mine.forEach(SseEmitter::complete);
    }

    private void send(UUID owner, String message) {
        for (var emitter : open.getOrDefault(owner, Set.of())) sender.submit(() -> {
            try {
                emitter.send(SseEmitter.event().name("notice").data(Map.of("message", message), MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException e) {
                emitter.completeWithError(e);
            }
        });
    }
}
