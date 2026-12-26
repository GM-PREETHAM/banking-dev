package in.aroha.bank;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.filter.OncePerRequestFilter;

class Devices extends OncePerRequestFilter {
    private final JdbcTemplate db;
    Devices(JdbcTemplate db){this.db=db;}
    protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)
            throws IOException, ServletException {
        if(req.getUserPrincipal()!=null){
            var session=req.getSession(false);
            var device=session==null?null:session.getAttribute("device");
            if(device==null || db.update("""
                update device_session set seen=now() where id=? and owner_id=? and not revoked
                and seen>now()-interval '10 minutes' and started>now()-interval '8 hours'
                """,device,UUID.fromString(req.getUserPrincipal().getName()))!=1){
                if(session!=null) session.invalidate();
                res.setStatus(401);
                return;
            }
        }
        chain.doFilter(req,res);
    }
}
