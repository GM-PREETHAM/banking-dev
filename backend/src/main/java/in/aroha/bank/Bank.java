package in.aroha.bank;
import java.math.BigDecimal;
import java.security.Principal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/bank")
class Bank {
 final JdbcTemplate db;
 final Identity auth;
 Bank(JdbcTemplate db, Identity auth){this.db=db;this.auth=auth;}
 record Command(UUID key,String action,String source,String target,String amount,UUID ref,String code){}
 static class Invalid extends RuntimeException { Invalid(String message){super(message);} }
 @ExceptionHandler(Invalid.class) Map<String,String> invalid(Invalid e){return Map.of("error",e.getMessage());}
 void check(boolean ok,String message){if(!ok)throw new Invalid(message);}
 boolean exists(String sql,Object... args){return Boolean.TRUE.equals(db.queryForObject("select exists("+sql+")",Boolean.class,args));}
 String role(UUID id){return db.queryForObject("select role from identity_login where customer_id=?",String.class,id);}
 @GetMapping
 Map<String,Object> view(Principal user){
  UUID id=UUID.fromString(user.getName());
  String role=role(id);
  Map<String,Object> result=new HashMap<>();
  if(role.equals("CUSTOMER")||role.equals("STAFF")){
   boolean own=role.equals("CUSTOMER");
   result.put("accounts",db.queryForList("""
    select account_number,kind,status,display_name,coalesce((select sum(delta) from posting where ledger=account_number),0) balance
    from account a join customer c on c.id=a.customer_id where (? or customer_id=?) order by a.created_at desc
    """,!own,id));
   result.put("orders",db.queryForList("select *,due::text as maturity, due<=current_date as ready from instruction where (owner=? or ?) order by created desc",id,!own));
   result.put("verified",exists("select 1 from customer where id=? and kyc_status='verified'",id));
   if(own)result.put("entries",db.queryForList("select p.* from posting p join account a on ledger=account_number where customer_id=? order by p.id desc",id));
  }else{
   check(role.equals("ADMIN"),"Administrator access required.");
   result.put("totals",db.queryForList("select memo,count(*) entries,sum(amount) volume from journal group by memo order by memo"));
   result.put("trial",db.queryForList("select ledger,sum(greatest(-delta,0)) debit,sum(greatest(delta,0)) credit,sum(delta) net from posting group by ledger order by ledger"));
   result.put("users",db.queryForList("select role,count(*) total from identity_login group by role"));
   result.put("audit",db.queryForList("select login,action,b.created from bank_command b join identity_login l on l.customer_id=b.actor order by created desc limit 50"));
  }
  return result;
 }
 BigDecimal balance(String number){return db.queryForObject("select coalesce(sum(delta),0) from posting where ledger=?",BigDecimal.class,number);}
 void post(UUID ref,String memo,String debit,String credit,BigDecimal value){
  if(debit.matches("[0-9]+"))check(balance(debit).compareTo(value)>=0,"Insufficient funds.");
  db.update("insert into journal(ref,memo,debit,credit,amount) values(?,?,?,?,?)",ref,memo,debit,credit,value);
 }
 @PostMapping @Transactional(rollbackFor=Exception.class)
 Map<String,String> command(Principal user,@RequestBody Command c)throws Exception{
  UUID id=UUID.fromString(user.getName());
  String action=Objects.toString(c.action(),""),source=Objects.toString(c.source(),"");
  boolean staff=role(id).equals("STAFF");
  check(c.key()!=null,"Missing request ID.");
  // Serialize changes in this single-branch sandbox, including balance checks.
  db.execute("select pg_advisory_xact_lock(782419)");
  check(!exists("select 1 from bank_command where id=?",c.key()),"Already processed. Refresh to see the result.");
  if(staff){
   if(Set.of("Activate","Freeze","Unfreeze","Close").contains(action)){
    String from=action.equals("Activate")?"pending":action.equals("Unfreeze")?"frozen":"active";
    String to=action.equals("Freeze")?"frozen":action.equals("Close")?"closed":"active";
    if(to.equals("closed"))check(balance(source).signum()==0&&!exists("select 1 from instruction where source=? and (state='pending' or (state='approved' and due is not null))",source),"Clear balances, requests and products before closing.");
    check(db.update("update account set status=? where account_number=? and status=?",to,source,from)==1,"Refresh the account list.");
   }else{
    check(Set.of("Approve","Decline").contains(action),"Invalid staff action.");
    var rows=db.queryForList("select * from instruction where id=? and state='pending' and owner<>?",c.ref(),id);
    check(!rows.isEmpty(),"Request already reviewed or unavailable.");
    var r=rows.getFirst();
    String op=(String)r.get("operation"),number=(String)r.get("source");
    boolean approve=action.equals("Approve");
    if(approve){
     check(exists("select 1 from account where account_number=? and status='active'",number),"Account is not active.");
     boolean out=op.equals("Withdrawal");
     String contra=op.equals("Loan")?"Loans":"Cash";
     post(c.ref(),op,out?number:contra,out?contra:number,(BigDecimal)r.get("amount"));
    }
    db.update("update instruction set reviewer=?,state=?,due=case when operation='Loan' and ? then current_date+90 end where id=?",id,approve?"approved":"declined",approve,c.ref());
   }
  }else{
   check(role(id).equals("CUSTOMER")&&exists("select 1 from customer where id=? and kyc_status='verified'",id),"Complete customer verification first.");
   if(action.equals("Open")){
    check(Set.of("Savings","Current").contains(Objects.toString(c.target(),"")),"Select an account type.");
    check(!exists("select 1 from account where customer_id=? and kind=? and status<>'closed'",id,c.target()),"You already have this account type.");
    db.update("insert into account(branch_id,customer_id,account_number,kind) select id,?,nextval('demo_number')::text,? from branch where code='BLR01'",id,c.target());
   }else{
    check(exists("select 1 from account where customer_id=? and account_number=? and status='active'",id,source),"Select your active account.");
    if(Set.of("Repay","Collect","Installment").contains(action)){
     var rows=db.queryForList("select *,due<=current_date as ready, current_date>=due-90+paid*30 as payable from instruction where id=? and source=? and owner=? and state='approved' and due is not null",c.ref(),source,id);
     check(!rows.isEmpty(),"Product is unavailable.");
     var r=rows.getFirst();String op=(String)r.get("operation");
     BigDecimal amount=(BigDecimal)r.get("amount");
     int paid=(Integer)r.get("paid");
     if(action.equals("Installment")){
      check(op.equals("RD")&&paid<3&&(Boolean)r.get("payable"),"Installment not yet due.");
      post(c.ref(),"RD installment",source,"RD",amount);
      db.update("update instruction set paid=paid+1 where id=?",c.ref());
     }else{
      if(action.equals("Repay")){
       check(op.equals("Loan"),"Select a loan.");
       post(c.ref(),"Loan repayment",source,"Loans",amount);
      }else{
       check(!op.equals("Loan")&&(Boolean)r.get("ready")&&paid== (op.equals("RD")?3:1),"Deposit not ready.");
       post(c.ref(),"Maturity",op,source,amount.multiply(BigDecimal.valueOf(paid)));
      }
      db.update("update instruction set state='settled' where id=?",c.ref());
     }
    }else{
     check(Set.of("Deposit","Withdrawal","Transfer","Loan","FD","RD").contains(action),"Unknown operation.");
     check(Objects.toString(c.amount(),"").matches("[0-9]{1,7}([.][0-9]{1,2})?"),"Use a positive INR amount with up to two decimal places.");
     BigDecimal amount=new BigDecimal(c.amount());
     check(amount.signum()>0&&amount.compareTo(BigDecimal.valueOf(1000000))<=0,"Enter ₹0.01 to ₹10,00,000.");
     boolean transfer=action.equals("Transfer"),product=Set.of("FD","RD").contains(action);
     if(transfer||action.equals("Withdrawal")){
      if(auth.limited()||auth.blocked(id)||!auth.fresh(id,c.code()))return Map.of("error","Use a fresh authenticator code or wait for the attempt limit to reset.");
      check(balance(source).compareTo(amount)>=0,"Insufficient funds.");
     }
     if(transfer)check(!source.equals(c.target())&&exists("select 1 from account where account_number=? and status='active'",c.target()),"Enter another active demo account.");
     db.update("insert into instruction(id,owner,operation,source,target,amount,state,due,paid) values(?,?,?,?,?,?,?,case when ? then current_date+90 end,?)",c.key(),id,action,source,transfer?c.target():null,amount,transfer||product?"approved":"pending",product,product?1:0);
     if(transfer||product)post(c.key(),action,source,transfer?c.target():action,amount);
     if(amount.compareTo(BigDecimal.valueOf(50000))>=0)auth.alert(id,"High value "+action+" · "+c.key());
     if(db.queryForObject("select count(*) from instruction where owner=? and created>now()-interval '5 minutes'",Integer.class,id)==3)auth.alert(id,"Multiple requests in five minutes");
    }
   }
  }
  db.update("insert into bank_command(id,actor,action) values(?,?,?)",c.key(),id,action);
  auth.audit(id,"Banking · "+action);
  return Map.of("ok","true");
 }
}
