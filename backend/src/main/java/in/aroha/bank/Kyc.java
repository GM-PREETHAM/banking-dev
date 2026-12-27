package in.aroha.bank;

import java.security.Principal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Kyc {
    private final JdbcTemplate db;
    Kyc(JdbcTemplate db){this.db=db;}
    record Form(String name,String dob,String address,String pin,String evidence,boolean consent){}
    record Decision(UUID id,String state,String note){}
    private final String nearby=" and exists(select 1 from customer c,customer w where c.id=customer_id and w.id=? and c.tenant is not distinct from w.tenant)";
    private String clean(String s){return Objects.toString(s,"").strip();}
    private void audit(UUID id,String event){
        db.update("insert into login_event(customer_id,action) values (?,?)",id,event);
    }
    @GetMapping("/kyc")
    List<Map<String,Object>> mine(Principal p){
        return db.queryForList("select id,customer_id,full_name,birth_date::text as birth_date,address,pin,evidence,submitted,state,note from kyc_case where customer_id=? order by submitted desc",UUID.fromString(p.getName()));
    }
    @PostMapping("/kyc") @Transactional
    Map<String,String> submit(Principal p,@RequestBody Form f){
        UUID owner=UUID.fromString(p.getName());
        String name=clean(f.name()),address=clean(f.address());
        LocalDate dob;
        try{dob=LocalDate.parse(clean(f.dob()));}catch(Exception ex){return Map.of("error","Enter a valid birth date.");}
        if(!f.consent()||!name.matches("[\\p{L}\\p{M} .'-]{2,80}")||!name.matches(".*\\p{L}.*")||
           dob.isAfter(LocalDate.now())||dob.getYear()<1900||address.length()<6||address.length()>160||
           !clean(f.pin()).matches("[1-9][0-9]{5}")||!Set.of("Passport","Voter ID","Demo passport","Demo voter ID").contains(clean(f.evidence())))
            return Map.of("error","Check the name, date, address, six-digit postal PIN and declaration.");
        String status=db.queryForObject("select kyc_status from customer where id=? for update",String.class,owner);
        if("verified".equals(status)||db.queryForObject("select exists(select 1 from kyc_case where customer_id=? and state='pending')",Boolean.class,owner))
            return Map.of("error","This profile is already submitted. Refresh to see its status.");
        db.update("insert into kyc_case(customer_id,full_name,birth_date,address,pin,evidence) values(?,?,?,?,?,?)",
            owner,name,dob,address,clean(f.pin()),clean(f.evidence()));
        db.update("update customer set kyc_status='pending' where id=?",owner);
        audit(owner,"KYC submitted");
        return Map.of("ok","true");
    }
    @GetMapping("/cases")
    List<Map<String,Object>> queue(Principal p){
        return db.queryForList("select id,customer_id,full_name,birth_date::text as birth_date,address,pin,evidence,submitted,state,note from kyc_case where state='pending'"+nearby+" order by submitted",UUID.fromString(p.getName()));
    }
    @PostMapping("/cases") @Transactional
    Map<String,String> decide(Principal p,@RequestBody Decision d){
        UUID actor=UUID.fromString(p.getName());
        String note=clean(d.note()),state=clean(d.state());
        if(!Set.of("verified","rejected").contains(state)||note.length()>200||("rejected".equals(state)&&note.length()<4))
            return Map.of("error","Provide a reason of at least four characters when returning a profile.");
        var rows=db.queryForList("""
            update kyc_case set state=?,note=?,reviewer=?,reviewed=now()
            where id=? and state='pending' and customer_id<>?
            """+nearby+" returning customer_id,full_name",state,note,actor,d.id(),actor,actor);
        if(rows.isEmpty())return Map.of("error","Case unavailable or already reviewed. Refresh the queue.");
        var r=rows.getFirst();
        UUID id=(UUID)r.get("customer_id");
        db.update("update customer set kyc_status=?,display_name=case when ?='verified' then ? else display_name end where id=?",state,state,r.get("full_name"),id);
        // Must not end in "rejected": that suffix counts as a failed sign-in in Identity.
        audit(id,"KYC "+("verified".equals(state)?"verified":"changes requested"));
        audit(actor,"KYC "+state+" · "+d.id());
        return Map.of("ok","true");
    }
}

