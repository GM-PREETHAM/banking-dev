package in.aroha.bank;

import java.security.*;
import java.time.Instant;
import java.util.*;
import jakarta.servlet.http.*;
import org.bouncycastle.util.encoders.Base32;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Identity {
    private final JdbcTemplate db;
    private final Factor factor;
    private final Notices notices;
    private final Argon2PasswordEncoder passwords = new Argon2PasswordEncoder(16,32,1,65536,3);
    private final String dummy = passwords.encode(UUID.randomUUID().toString());
    private final DemoMode demo;
    private final Limiter limiter;
    private final Visitors visitors;
    private final Live live;
    Identity(JdbcTemplate db, Factor factor, Notices notices, DemoMode demo, Limiter limiter, Visitors visitors, Live live) { this.db=db; this.factor=factor; this.notices=notices; this.demo=demo; this.limiter=limiter; this.visitors=visitors; this.live=live; }

    record Input(String login,String password,String invitation) {}
    record Check(String code) {}
    record Pending(UUID id,String login,String hash,byte[] secret,long expires) {}
    record Account(UUID id,String hash,byte[] encrypted) {}
    private long now(){return Instant.now().getEpochSecond();}
    /** Counts sign-in and payment-code attempts for each visitor, across all their sessions. */
    boolean limited(){return !limiter.allow("sign-in",15);}
    // Each check needs 64 MB, so only one runs at a time.
    private synchronized String hash(String password){return passwords.encode(password);}
    private synchronized boolean matches(String password,String hash){return passwords.matches(password,hash);}
    void audit(UUID id,String event){
        db.update("insert into login_event(customer_id,action) values (?,?)",id,event);
        if(id==null)return;
        if(event.endsWith("rejected")){
            int n=db.queryForObject("select count(*) from login_event where customer_id=? and action like '%rejected' and occurred_at>now()-interval '10 minutes'",Integer.class,id);
            if(n==3)alert(id,"Repeated authentication failures");
        }
    }
    @GetMapping("/token") Map<String,String> token(CsrfToken token){
        return Map.of("token",token.getToken());
    }

    @PostMapping({"/register","/login"})
    Map<String,String> start(@RequestBody Input input,HttpServletRequest request,Principal user) throws Exception {
        var session=request.getSession();
        session.removeAttribute("pending");
        session.removeAttribute("invite");
        if(user!=null || limited()) return Map.of("error","Sign out or wait a minute before retrying.");
        String login=Objects.toString(input.login(),"").strip().toLowerCase(Locale.ROOT);
        String password=Objects.toString(input.password(),"");
        if(!login.matches("[a-z0-9._-]{4,40}") || password.length()<15 || password.length()>128 || password.isBlank())
            return Map.of("error","Check your login ID and password length.");
        boolean registering=request.getServletPath().equals("/api/register");
        var accounts=db.query("select * from identity_login where login=?",
            (r,i)->new Account(r.getObject("customer_id",UUID.class),r.getString("password_hash"),r.getBytes("otp_secret")),login);
        var account=accounts.isEmpty()?null:accounts.getFirst();
        var failure=Map.of("error","Unable to continue. Check your details or try another ID.");
        request.changeSessionId();
        if(registering){
            if(demo.online() && Objects.toString(input.invitation(),"").isBlank())
                return Map.of("error","Staff sign-ups are closed. Use Open an account instead.");
            String hash=hash(password);
            if(account!=null) return failure;
            if(input.invitation()!=null && !input.invitation().isBlank()){
                byte[] invite=digest(input.invitation().strip());
                if(!db.queryForObject("select exists(select 1 from access_invite where digest=? and expires_at>now())",Boolean.class,invite))return failure;
                session.setAttribute("invite",invite);
            }
            byte[] secret=factor.random(20);
            session.setAttribute("pending",new Pending(UUID.randomUUID(),login,hash,secret,now()+300));
            return Map.of("setup",Base32.toBase32String(secret));
        }
        if(account!=null && blocked(account.id()))return failure;
        if(!matches(password,account==null?dummy:account.hash()) || account==null){
            audit(account==null?null:account.id(),"Password rejected");
            return failure;
        }
        session.setAttribute("pending",new Pending(account.id(),login,null,
            factor.protect(account.encrypted(),account.id(),false),now()+180));
        return Map.of("next","verify");
    }

    @Transactional(rollbackFor=Exception.class)
    @PostMapping("/verify")
    Map<String,String> verify(@RequestBody Check check,HttpServletRequest req,HttpServletResponse res) throws Exception {
        var session=req.getSession();
        Pending p;
        synchronized(session){
            p=(Pending)session.getAttribute("pending");
            session.removeAttribute("pending");
        }
        var failure=Map.of("error","Code invalid, expired or already used. Start again with a new code.");
        if(p==null || p.expires()<=now() || limited()) return failure;
        long step=Factor.match(p.secret(),check.code(),now()/30);
        if(step<0){
            if(p.hash()==null) audit(p.id(),"Code rejected");
            return failure;
        }
        String recovery=null;
        if(p.hash()!=null){
            db.update("insert into customer(id,display_name) values (?,?)",p.id(),p.login());
            int created=db.update("insert into identity_login(customer_id,login,password_hash,otp_secret,last_step) values (?,?,?,?,?) on conflict(login) do nothing",
                p.id(),p.login(),p.hash(),factor.protect(p.secret(),p.id(),true),step);
            if(created==0){
                db.update("delete from customer where id=?",p.id());
                return failure;
            }
            byte[] invite=(byte[])session.getAttribute("invite");
            if(invite!=null){
                var roles=db.queryForList("delete from access_invite where digest=? and expires_at>now() returning role",String.class,invite);
                if(roles.isEmpty()){
                    org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                    return failure;
                }
                db.update("update identity_login set role=? where customer_id=?",roles.getFirst(),p.id());
            }
            recovery=rotate(p.id());
            audit(p.id(),"Identity registered");
        } else if(db.update("update identity_login set last_step=? where customer_id=? and last_step<?",step,p.id(),step)!=1){
            audit(p.id(),"Code replay rejected");
            return failure;
        }
        String role=db.queryForObject("select role from identity_login where customer_id=?",String.class,p.id());
        String label=browser(req);
        if(p.hash()==null && !db.queryForObject("select exists(select 1 from device_session where owner_id=? and label=?)",Boolean.class,p.id(),label))alert(p.id(),"New browser type");
        if(p.hash()==null && role.equals("CUSTOMER"))notices.tell(p.id(),"New sign-in from "+label+".");
        enter(p.id(),role,label,req,res);
        return recovery==null?Map.of("ok","true"):Map.of("ok","true","recovery",recovery);
    }
    static String browser(HttpServletRequest req){
        String agent=Objects.toString(req.getHeader("User-Agent"),"");
        return (agent.contains("Edg/")?"Edge":agent.contains("Firefox")?"Firefox":agent.contains("Chrome")?"Chrome":agent.contains("Safari")?"Safari":"Browser")
            +(agent.contains("Windows")?" on Windows":agent.contains("Android")?" on Android":agent.contains("iPhone")?" on iPhone":"");
    }
    /** Starts a new signed-in session. The caller has already checked who this is. */
    void enter(UUID id,String role,String label,HttpServletRequest req,HttpServletResponse res){
        var old=req.getSession(false);
        if(old!=null){
            db.update("update device_session set revoked=true where id=?",old.getAttribute("device"));
            old.invalidate();
        }
        UUID device=UUID.randomUUID();
        db.update("insert into device_session(id,owner_id,label) values(?,?,?)",device,id,label);
        audit(id,"Signed in");
        req.getSession(true).setAttribute("device",device);
        var context=SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(id.toString(),null,
            List.of(new SimpleGrantedAuthority("ROLE_"+role))));
        new HttpSessionSecurityContextRepository().saveContext(context,req,res);
    }
    byte[] digest(String text) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(Objects.toString(text,"").getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    boolean blocked(UUID id){
        return db.queryForObject("select count(*)>=5 from login_event where customer_id=? and action like '%rejected' and occurred_at>now()-interval '5 minutes'",Boolean.class,id);
    }
    void alert(UUID id,String reason){
        db.update("insert into risk_alert(owner_id,reason) values (?,?)",id,reason);
    }
    String rotate(UUID id) throws GeneralSecurityException {
        String value=HexFormat.of().formatHex(factor.random(20));
        db.update("update identity_login set recovery_digest=? where customer_id=?",digest(value),id);
        return value;
    }
    record Reset(String login,String password,String recovery,String code){}
    @PostMapping("/reset") @Transactional(rollbackFor=Exception.class)
    Map<String,String> reset(@RequestBody Reset r,Principal user) throws Exception {
        var failure=Map.of("error","Check your recovery key, login and fresh authenticator code. Wait five minutes after repeated failures.");
        if(user!=null || limited() || r.password()==null || r.password().isBlank() || r.password().length()<15 || r.password().length()>128)return failure;
        var found=db.queryForList("select customer_id from identity_login where login=? and recovery_digest=? for update",UUID.class,
            Objects.toString(r.login(),"").strip().toLowerCase(Locale.ROOT),digest(Objects.toString(r.recovery(),"").strip()));
        if(found.isEmpty())return failure;
        UUID id=found.getFirst();
        if(blocked(id)||!fresh(id,r.code()))return failure;
        db.update("update identity_login set password_hash=? where customer_id=?",hash(r.password()),id);
        db.update("update device_session set revoked=true where owner_id=?",id);
        live.close(id);
        alert(id,"Password recovered");
        audit(id,"Password recovered");
        return Map.of("recovery",rotate(id));
    }
    boolean fresh(UUID id,String code) throws Exception {
        byte[] secret=factor.protect(db.queryForObject("select otp_secret from identity_login where customer_id=?",byte[].class,id),id,false);
        long step=Factor.match(secret,code,now()/30);
        if(step>=0 && db.update("update identity_login set last_step=? where customer_id=? and last_step<?",step,id,step)==1)return true;
        audit(id,"Code rejected");
        return false;
    }
    @PostMapping("/recovery") @Transactional(rollbackFor=Exception.class)
    Map<String,String> replace(@RequestBody Check check,Principal user) throws Exception {
        UUID id=UUID.fromString(user.getName());
        if(visitors.managed(id)||limited()||blocked(id)||!fresh(id,check.code()))return Map.of("error","Wait for a fresh authenticator code and try again.");
        audit(id,"Recovery key replaced");
        return Map.of("recovery",rotate(id));
    }
    record Device(UUID id){}
    @PostMapping("/revoke")
    Map<String,Boolean> revoke(@RequestBody Device d,Principal user,HttpSession session){
        UUID id=UUID.fromString(user.getName());
        if(visitors.managed(id))return Map.of("ok",false);
        int changed=db.update("update device_session set revoked=true where owner_id=? and id=? and id<>? and not revoked",id,d.id(),session.getAttribute("device"));
        if(changed==1){audit(id,"Session revoked");live.close(id);}
        return Map.of("ok",changed==1);
    }
    record Contact(String channel,String address){}
    record Challenge(Contact contact,byte[] digest,long expires){}
    @PostMapping("/contact")
    Map<String,String> contact(@RequestBody Contact c,HttpSession session) throws Exception {
        if(!"local".equals(System.getenv("SPRING_PROFILES_ACTIVE")) && !Boolean.getBoolean("aroha.demoContacts"))
            return Map.of("error","Local delivery is disabled.");
        if(limited() || c.address()==null || !(("email".equals(c.channel()) && c.address().matches("[a-zA-Z0-9._-]{1,40}@example[.]test"))
            || ("mobile".equals(c.channel()) && c.address().matches("00000[0-9]{5}"))))
            return Map.of("error","Use an address in the format shown and wait a minute between repeated attempts.");
        String code=String.format(Locale.ROOT,"%06d",new SecureRandom().nextInt(1000000));
        session.setAttribute("contact",new Challenge(c,digest(code),now()+120));
        java.nio.file.Files.writeString(java.nio.file.Path.of(".tools","code-"+c.channel()+".txt"),c.address()+" "+code);
        return Map.of("ok","true");
    }
    @PostMapping("/confirm")
    Map<String,String> confirm(@RequestBody Check input,Principal user,HttpSession session)throws Exception{
        Challenge c;
        synchronized(session){
            c=(Challenge)session.getAttribute("contact");
            session.removeAttribute("contact");
        }
        if(c==null||c.expires()<=now()||!MessageDigest.isEqual(c.digest(),digest(input.code())))return Map.of("error","Code expired or incorrect. Request another.");
        UUID id=UUID.fromString(user.getName());
        db.update("email".equals(c.contact().channel())?"update identity_login set email_demo=? where customer_id=?":"update identity_login set mobile_demo=? where customer_id=?",c.contact().address(),id);
        audit(id,("email".equals(c.contact().channel())?"Email":"Mobile")+" confirmed");
        return Map.of("ok","true");
    }
    @GetMapping("/alerts")
    List<Map<String,Object>> alerts(Principal user){
        return db.queryForList("select a.id,l.login,a.reason,a.opened from risk_alert a join identity_login l on l.customer_id=a.owner_id join customer c on c.id=a.owner_id where reviewed_at is null and c.tenant is not distinct from ?::uuid order by opened desc limit 50",visitors.tenant(UUID.fromString(user.getName())));
    }
    record Review(long id){}
    @PostMapping("/review")
    Map<String,Boolean> review(@RequestBody Review r,Principal user){
        UUID id=UUID.fromString(user.getName());
        int n=db.update("update risk_alert set reviewed_by=?, reviewed_at=now() where id=? and reviewed_at is null and owner_id<>? and owner_id in (select id from customer where tenant is not distinct from ?::uuid)",id,r.id(),id,visitors.tenant(id));
        if(n==1)audit(id,"Reviewed alert "+r.id());
        return Map.of("ok",n==1);
    }
    private String name(UUID id){return db.queryForObject("select display_name from customer where id=?",String.class,id);}
    @GetMapping("/me")
    Map<String,Object> profile(Principal user,HttpSession session){
        UUID id=UUID.fromString(user.getName());
        // Visitors share these accounts, so they must not see each other's browsers or activity.
        if(visitors.managed(id))return Map.of("name",name(id),"login",db.queryForObject("select login from identity_login where customer_id=?",String.class,id),"demo",true,"private",visitors.tenant(id)!=null,
            "details",db.queryForMap("select role,email_demo,mobile_demo from identity_login where customer_id=?",id),"devices",List.of(),"history",List.of());
        return Map.of("name",name(id),"login",db.queryForObject("select login from identity_login where customer_id=?",String.class,id),
            "details",db.queryForMap("select role,email_demo,mobile_demo from identity_login where customer_id=?",id),
            "devices",db.queryForList("select id,label,seen,id=? as current_device from device_session where owner_id=? and not revoked and seen>now()-interval '10 minutes' and started>now()-interval '8 hours' order by started desc",session.getAttribute("device"),id),
            "history",db.queryForList("select regexp_replace(action,'^Demo ','') as action,occurred_at from login_event where customer_id=? order by id desc limit 5",id));
    }
    @PostMapping("/exit")
    void exit(Principal user,HttpSession session){
        db.update("update device_session set revoked=true where id=?",session.getAttribute("device"));
        audit(UUID.fromString(user.getName()),"Signed out");
        live.close(UUID.fromString(user.getName()));
        session.invalidate();
        SecurityContextHolder.clearContext();
    }
}

