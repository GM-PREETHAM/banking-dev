package in.aroha.bank;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Messages shown to a customer inside the app. */
@Component
class Notices {
    private final JdbcTemplate db;

    Notices(JdbcTemplate db) {
        this.db = db;
    }

    void tell(UUID owner, String message) {
        db.update("insert into notice(owner,message) values(?,?)", owner, message);
    }

    void tellAccountOwner(String account, String message) {
        db.update("insert into notice(owner,message) select customer_id,? from account where account_number=?", message, account);
    }

    List<Map<String, Object>> of(UUID owner) {
        return db.queryForList("select id,message,day::text as day,seen from notice where owner=? order by id desc limit 30", owner);
    }

    void markSeen(UUID owner) {
        db.update("update notice set seen=true where owner=? and not seen", owner);
    }
}
