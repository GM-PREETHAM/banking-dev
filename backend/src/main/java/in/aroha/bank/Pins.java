package in.aroha.bank;

import static in.aroha.bank.Invalid.check;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Component;

/** Six-digit payment PINs. Each is hashed and then encrypted, because so few digits could be guessed from a hash alone. */
@Component
class Pins {
    private static final int TRIES = 5;
    private final Argon2PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 16384, 2);
    private final JdbcTemplate db;
    private final Factor factor;
    private final Notices notices;

    Pins(JdbcTemplate db, Factor factor, Notices notices) {
        this.db = db;
        this.factor = factor;
        this.notices = notices;
    }

    static void checkStrength(String pin) {
        check(pin != null && pin.matches("[0-9]{6}"), "Choose a PIN of 6 digits.");
        check(pin.chars().distinct().count() > 2 && !"01234567890".contains(pin) && !"09876543210".contains(pin),
            "That PIN is too easy to guess. Choose another.");
    }

    void set(UUID owner, String pin) throws GeneralSecurityException {
        checkStrength(pin);
        byte[] hash;
        synchronized (this) {
            hash = encoder.encode(pin).getBytes(StandardCharsets.UTF_8);
        }
        db.update("update customer set pin_hash=?,pin_wrong=0,pin_retry=null where id=?", factor.protect(hash, owner, true), owner);
    }

    boolean isSet(UUID owner) {
        return db.queryForObject("select pin_hash is not null from customer where id=?", Boolean.class, owner);
    }

    /** Checks a PIN. Five wrong tries pause PIN payments for 15 minutes. The caller must not roll back a refusal. */
    boolean accepted(UUID owner, String pin) throws GeneralSecurityException {
        var rows = db.queryForList("select pin_hash from customer where id=? and pin_hash is not null and (pin_retry is null or pin_retry<=now())", byte[].class, owner);
        if (rows.isEmpty() || pin == null || !pin.matches("[0-9]{6}")) return false;
        String hash = new String(factor.protect(rows.getFirst(), owner, false), StandardCharsets.UTF_8);
        boolean right;
        synchronized (this) {
            right = encoder.matches(pin, hash);
        }
        if (right) {
            db.update("update customer set pin_wrong=0,pin_retry=null where id=?", owner);
            return true;
        }
        int wrong = db.queryForObject("update customer set pin_wrong=pin_wrong+1 where id=? returning pin_wrong", Integer.class, owner);
        if (wrong >= TRIES) {
            db.update("update customer set pin_wrong=0,pin_retry=now()+interval '15 minutes' where id=?", owner);
            db.update("insert into risk_alert(owner_id,reason) values(?,'Payment PIN locked')", owner);
            notices.tell(owner, "Your payment PIN is locked for 15 minutes after 5 wrong tries.");
        }
        return false;
    }
}
