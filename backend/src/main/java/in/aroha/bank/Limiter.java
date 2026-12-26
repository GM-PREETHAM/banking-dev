package in.aroha.bank;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Counts attempts per visitor over the last minute, so one person cannot use up everyone's allowance. */
@Component
class Limiter {
    private static final int VISITORS = 10000;
    private final Map<String, Deque<Long>> attempts = new HashMap<>();
    private final String header;

    /** The header is only set when the host always overwrites it. Otherwise a visitor could invent addresses. */
    Limiter(@Value("${aroha.client-ip-header:}") String header) {
        this.header = header.strip();
    }

    boolean allow(String action, int perMinute) {
        return allow(action, perMinute, visitor());
    }

    synchronized boolean allow(String action, int perMinute, String visitor) {
        long now = Instant.now().getEpochSecond();
        String key = action + " " + visitor;
        if (attempts.size() >= VISITORS && !attempts.containsKey(key)) {
            attempts.values().removeIf(times -> times.peekLast() <= now - 60);
            if (attempts.size() >= VISITORS) return false;
        }
        var times = attempts.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!times.isEmpty() && times.peek() <= now - 60) times.remove();
        if (times.size() >= perMinute) return false;
        times.add(now);
        return true;
    }

    synchronized void clear() {
        attempts.clear();
    }

    private String visitor() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes current)) return "none";
        HttpServletRequest request = current.getRequest();
        String forwarded = header.isEmpty() ? null : request.getHeader(header);
        return network(forwarded == null || forwarded.isBlank() ? request.getRemoteAddr() : forwarded.split(",")[0].strip());
    }

    /** One home or phone usually has a whole IPv6 /64, so those count as one visitor. */
    static String network(String address) {
        if (!address.contains(":") || !address.matches("[0-9a-fA-F:.]{2,45}")) return address.length() > 45 ? "other" : address;
        try {
            byte[] bytes = InetAddress.getByName(address).getAddress();
            return bytes.length == 16 ? HexFormat.of().formatHex(Arrays.copyOf(bytes, 8)) : InetAddress.getByAddress(bytes).getHostAddress();
        } catch (java.net.UnknownHostException e) {
            return "other";
        }
    }
}
