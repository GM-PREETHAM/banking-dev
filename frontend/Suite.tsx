import {useEffect,useState,type ReactNode} from 'react'
import {ArrowLeftRight,Bell,FileText,House,Landmark,RefreshCw,UserRound,Wallet,Eye,EyeOff} from 'lucide-react'
import Kyc from './Kyc'
import {Alerts,post,type Profile} from './Center'
import Flow from './Flow'
import Notices from './Notices'
import Orders from './Orders'
import Payees from './Payees'
import Receipt from './Receipt'
import Report from './Report'
import Schedules from './Schedules'
import Statement from './StatementPage'
import {DayClose,Reversals} from './DayClose'
import {BankTransfer,PayBill} from './Money'
import {Receive,Requests,Scan,SendMoney,SetUpPayments,payIdFrom} from './Pay'
import {QuickActions,Recent,type Panel} from './Home'
import LoanApply from './LoanApply'
import {cash,empty,showDay,type Command,type Data,type Order} from './types'
import './suite.css'
const TABS:Record<string,string[]>={
 ADMIN:['Reports','End of day','Reversals','Risk alerts','Activity'],
 STAFF:['Accounts','Requests','Verification'],
 CUSTOMER:['Home','Payments','Products','Statement','Profile']}
const ICONS:Record<string,typeof Bell>={Home:House,Payments:ArrowLeftRight,Products:Landmark,Statement:FileText,Profile:UserRound}
const NEEDS_PIN=['Pay','Pay request','Bill'],NEEDS_CODE=['Withdrawal','Transfer','Schedule payment','Bank transfer','Set up payments']
/** These show a receipt as soon as they are sent. */
const PAYMENTS=['Pay','Pay request','Bill','Bank transfer']
const SHOWN:Record<string,string>={Pay:'payment','Pay request':'payment',Bill:'bill payment',Loan:'loan application'}
const HINTS:Record<string,string>={
 Deposit:'Staff approval required.',
 Withdrawal:'Staff approval required. The money is held until then. Up to ₹1,00,000 a day.',
 Transfer:'Up to ₹2,00,000 a day. ₹50,000 or more to someone else waits for staff approval. New recipients can receive ₹10,000 a day until the business day after you save them.',
 FD:'Funds locked until maturity, then paid into your account with interest.',
 RD:'Three equal payments on days 0, 30 and 60, collected automatically. Paid out after day 90.'}
type Person={name:string,payId:string}
function recentPeople():Person[]{try{return JSON.parse(sessionStorage.getItem('aroha-people')||'[]')}catch{return []}}
export default function Suite({profile,children}:{profile:Profile,children:ReactNode}){
 const name=profile.name,role=profile.details.role
 const staff=role==='STAFF',admin=role==='ADMIN',customer=!staff&&!admin
 const [loaded,set]=useState<Data>(),[message,tell]=useState(''),[busy,wait]=useState(false),[hidden,hide]=useState(false)
 const [pending,confirm]=useState<(Command&{key:string})>(),[query,search]=useState(''),[op,choose]=useState('Deposit'),[to,recipient]=useState('')
 const [receipt,open]=useState<Order>(),[fresh,sent]=useState(false),[bell,ring]=useState(false)
 const [panel,show]=useState<Panel>(),[payTo,prefill]=useState(''),[toast,pop]=useState(''),[wrong,refuse]=useState('')
 const tabs=TABS[role]||TABS.CUSTOMER
 const [tab,select]=useState(tabs[0])
 const data=loaded||empty
 async function load(){
  const r=await fetch('/api/bank')
  if(!r.ok)throw Error()
  const next:Data={...empty,...await r.json()}
  set(next)
  return next
 }
 function refresh(){tell('');void load().catch(()=>tell('Refresh failed. Please sign in again.'))}
 useEffect(refresh,[])
 // New activity arrives by itself. The browser reconnects each minute and whenever the connection drops.
 useEffect(()=>{
  if(!customer)return
  const feed=new EventSource('/api/bank/events')
  let first=true
  feed.addEventListener('ready',()=>{if(first)first=false;else void load().catch(()=>{})})
  feed.addEventListener('notice',e=>{pop(JSON.parse((e as MessageEvent).data).message);void load().catch(()=>{})})
  return ()=>feed.close()
 },[customer])
 useEffect(()=>{if(!toast)return;const t=setTimeout(()=>pop(''),6000);return ()=>clearTimeout(t)},[toast])
 // A scanned payment link opens the payment, but never fills in an amount or sends anything.
 useEffect(()=>{
  const id=payIdFrom(new URLSearchParams(location.search).get('pay')||'')
  if(!customer||!id||!loaded)return
  history.replaceState(null,'','/')
  if(loaded.pinSet&&loaded.accounts.some(a=>a.status==='active')){prefill(id);show('Send')}
 },[customer,!!loaded])
 function remember(p:Person){try{sessionStorage.setItem('aroha-people',JSON.stringify([p,...recentPeople().filter(x=>x.payId!==p.payId)].slice(0,4)))}catch{/* Storage can be blocked */}}
 function ask(c:Command){tell('');refuse('');show(undefined);confirm({...c,key:crypto.randomUUID()})}
 async function submit(values:Record<string,FormDataEntryValue>){
  wait(true);refuse('')
  try{
   const {person:_,...command}=pending!
   const result=await post('bank',{...command,...values})
   if(result.error&&values.pin){refuse(result.error);return}
   confirm(undefined)
   tell(result.error||'Saved · '+command.action)
   const next=await load()
   const paid=!result.error&&PAYMENTS.includes(command.action)&&next.orders.find(o=>o.id===command.key)
   if(paid){sent(true);open(paid)}
  }catch{tell('Connection interrupted. Refresh and check activity before retrying.')}
  finally{wait(false)}
 }
 async function toggleBell(){
  ring(!bell)
  // The New labels stay while the list is open and clear when it is closed.
  if(bell)await load().catch(()=>{});else if(unseen)await post('bank/seen').catch(()=>{})
 }
 const unseen=data.notices.filter(n=>!n.seen).length
 const active=data.accounts.filter(a=>a.status==='active')
 const balance=active.reduce((s,a)=>s+a.balance,0),available=active.reduce((s,a)=>s+(a.available??a.balance),0)
 const accounts=<section><h2>{staff?'Branch accounts':'Your accounts'}</h2>
 {staff&&<input value={query} placeholder="Search name or account" aria-label="Search accounts" onChange={e=>search(e.target.value)}/>}
 {data.accounts.filter(a=>(a.display_name+a.account_number).toLowerCase().includes(query.toLowerCase())).map(a=>{
 const source=a.account_number,held=a.balance-(a.available??a.balance)
 return <div className="row" key={source}><div><b>{a.kind} · {source}</b><small>{staff?a.display_name+' · ':''}{a.status}{held>0&&!hidden&&' · '+cash(held)+' on hold'}</small></div><b>{hidden?'••••':cash(a.balance)}</b>
 {staff&&<div className="actions">{(a.status==='pending'?['Activate']:a.status==='active'?['Freeze','Close']:a.status==='frozen'?['Unfreeze']:[]).map(action=><button type="button" key={action} onClick={()=>ask({action,source})}>{action}</button>)}</div>}</div>})}
 {!data.accounts.length&&<p>No accounts yet.</p>}
 {customer&&(data.verified?<div className="actions">{!loaded?null:['Savings','Current'].filter(kind=>!data.accounts.some(a=>a.kind===kind&&a.status!=='closed')).map(kind=><button key={kind} onClick={()=>ask({action:'Open',target:kind})}>Open {kind}</button>)}</div>:<button onClick={()=>select('Profile')}>Complete verification first</button>)}</section>
 const orders=<Orders orders={data.orders} staff={staff} installments={data.installments} ask={ask} onReceipt={o=>{sent(false);open(o)}}/>
 const form=<section><h2>{tab==='Products'?'Open a deposit':'Cash and account transfers'}</h2>
 <form onSubmit={e=>{e.preventDefault();ask({action:op,...Object.fromEntries(new FormData(e.currentTarget))})}}>
 <label>Operation<select value={op} onChange={e=>choose(e.target.value)}>{(tab==='Payments'?['Deposit','Withdrawal','Transfer']:['FD','RD']).map(x=><option key={x}>{x}</option>)}</select></label>
 <label>Account<select required name="source">{active.map(a=><option key={a.account_number} value={a.account_number}>{a.kind} · {a.account_number}</option>)}</select></label>
 {op==='Transfer'&&<label>Recipient account<input required name="target" pattern="[0-9]{12}" inputMode="numeric" list="payees" value={to} onChange={e=>recipient(e.target.value)}/><datalist id="payees">{data.payees.map(p=><option key={p.id} value={p.account_number}>{p.nickname}</option>)}</datalist></label>}
 <label>Amount in INR<input required name="amount" inputMode="decimal" placeholder="0.00"/></label>
 {tab==='Products'&&<p>90 days · {data.rates[op]??0}% simple interest a year</p>}
 <small>{HINTS[op]}</small>
 <button className="primary" disabled={!active.length}>{active.length?'Review request':'Active account required'}</button></form></section>
 return <main className={customer?'suite customer':'suite'}>
 <div className="intro"><div><small>{customer?'PERSONAL BANKING':role+' DESK'}{data.today&&' · '+showDay(data.today)}</small><h1>{admin?'Administration':staff?'Branch overview':'Hello, '+name}</h1></div>
 <div className="actions">{customer&&<button type="button" aria-label="Notifications" aria-expanded={bell} onClick={()=>void toggleBell()}><Bell size={18}/>{!bell&&unseen>0&&<span className="count">{unseen}</span>}</button>}
 <button aria-label="Refresh banking" onClick={refresh}><RefreshCw size={18}/> Refresh</button></div></div>
 <div className="banktabs">{tabs.map(t=><button key={t} aria-pressed={tab===t} onClick={()=>{select(t);tell('');search('');choose(t==='Products'?'FD':'Deposit');refresh();scrollTo(0,0)}}>{customer&&(()=>{const Icon=ICONS[t];return <Icon size={20}/>})()}{t}</button>)}</div>
 {toast&&<div className="toast" role="status"><Bell size={18}/>{toast}</div>}
 {message&&<p role="status">{message}</p>}
 {bell&&<Notices notices={data.notices}/>}
 {receipt&&<Receipt order={receipt} fresh={fresh} close={()=>open(undefined)}/>}
 {pending&&<dialog open aria-label="Confirm request" ref={el=>{if(el&&!el.matches(':modal')){el.close();el.showModal()}}} onCancel={e=>{e.preventDefault();if(!busy)confirm(undefined)}}>
 <form onSubmit={e=>{e.preventDefault();void submit(Object.fromEntries(new FormData(e.currentTarget)))}}>
 <h2>Confirm {SHOWN[pending.action]||pending.action}</h2>{pending.amount&&<div className="total">{cash(Number(pending.amount))}</div>}<p>{pending.person||pending.name}</p>
 <div>{pending.source&&'Account '+pending.source} {pending.target&&'→ '+pending.target}</div>{pending.mode&&<div>{pending.mode}</div>}{pending.note&&<div>“{pending.note}”</div>}
 {pending.action==='Loan'&&<div>{pending.term} monthly EMIs. Staff will review your application.</div>}
 {pending.action==='End of day'&&<div>Close {pending.term==='1'?'1 day':pending.term+' days'} for everyone in this bank.</div>}
 {pending.action==='Schedule payment'&&<div>{pending.every==='Once'?'One payment':pending.term+' payments, one every '+pending.every?.toLowerCase()} from {showDay(pending.start)}</div>}
 {pending.action==='Reverse'&&<label>Reason<input autoFocus name="name" required minLength={4} maxLength={200} placeholder="Why should this be reversed?"/></label>}
 {(data.approve==='pin'?[...NEEDS_PIN,...NEEDS_CODE]:data.approve==='code'?NEEDS_PIN:[]).includes(pending.action)&&<label>Your 6-digit PIN<input autoFocus name="pin" type="password" required pattern="[0-9]{6}" maxLength={6} inputMode="numeric" autoComplete="off"/></label>}
 {wrong&&<p role="alert">{wrong}</p>}
 {data.approve==='code'&&customer&&NEEDS_CODE.includes(pending.action)&&<label>Fresh authenticator code<input autoFocus name="code" required pattern="[0-9]{6}" inputMode="numeric"/></label>}
 <button disabled={busy} className="primary">Confirm request</button><button type="button" disabled={busy} onClick={()=>confirm(undefined)}>Cancel</button></form></dialog>}
 {!loaded&&!message&&<p role="status">Loading…</p>}
 {loaded&&<>
 {panel==='Send'&&<SendMoney start={payTo} accounts={active} recent={recentPeople()} ask={ask} remember={remember} close={()=>show(undefined)}/>}
 {panel==='Request'&&<SendMoney request accounts={active} recent={recentPeople()} ask={ask} remember={remember} close={()=>show(undefined)}/>}
 {panel==='Scan'&&<Scan found={id=>{prefill(id);show('Send')}} type={()=>{prefill('');show('Send')}} close={()=>show(undefined)}/>}
 {panel==='Receive'&&<Receive data={data} name={name} close={()=>show(undefined)}/>}
 {panel==='Bank'&&<BankTransfer data={data} accounts={active} ask={ask} close={()=>show(undefined)}/>}
 {panel==='Bills'&&<PayBill data={data} accounts={active} ask={ask} close={()=>show(undefined)}/>}
 {tab==='Home'&&<div className="grid"><div><article><h2><Wallet/>Total balance<button aria-label="Toggle balance" onClick={()=>hide(!hidden)}>{hidden?<EyeOff/>:<Eye/>}</button></h2><div className="total">{hidden?'••••':cash(balance)}</div>{!hidden&&available<balance&&'Available '+cash(available)+' · '}{data.payId||active.length+' active accounts'}</article>
 <QuickActions ready={p=>p==='Loans'||p==='Statement'||!!active.length&&(p==='Bank'||data.pinSet)} open={p=>{if(p==='Loans')select('Products');else if(p==='Statement')select('Statement');else{prefill('');show(p)}}}/>
 <Requests requests={data.requests} accounts={active} ask={ask}/>{accounts}
 {!!active.length&&!data.pinSet&&<SetUpPayments ask={ask}/>}
 <Recent entries={data.entries} hidden={hidden} all={()=>select('Statement')}/>
 {!hidden&&<Flow entries={data.entries} own={data.accounts.map(a=>a.account_number)} today={data.today}/>}</div><aside>{children}</aside></div>}
 {tab==='Accounts'&&accounts}
 {tab==='Requests'&&orders}
 {['Profile','Verification'].includes(tab)&&<Kyc staff={staff}/>}
 {tab==='Payments'&&<div className="grid" key={tab}><div>{form}{data.verified&&<Schedules schedules={data.schedules} accounts={active} payees={data.payees} today={data.today} ask={ask}/>}</div>
 <div>{data.verified&&<Payees payees={data.payees} onPay={account=>{choose('Transfer');recipient(account)}} onSave={(name,target)=>ask({action:'Save payee',name,target})} onRemove={p=>ask({action:'Remove payee',ref:p.id,name:p.nickname})}/>}{orders}</div></div>}
 {tab==='Products'&&<div className="grid" key={tab}><div><LoanApply loans={data.loans} accounts={active} ask={ask}/>{form}</div><div>{orders}</div></div>}
 {tab==='Statement'&&<Statement login={name} accounts={data.accounts} entries={data.entries} orders={data.orders}/>}
 {tab==='Reports'&&<><Report title="Transaction volume · INR" rows={data.totals}/><Report title="Trial balance · INR" rows={data.trial}/><Report title="Registered users" rows={data.users}/></>}
 {tab==='End of day'&&<DayClose today={data.today} checks={data.checks} closes={data.closes} ask={ask}/>}
 {tab==='Reversals'&&<Reversals reversals={data.reversals} ask={ask}/>}
 {tab==='Activity'&&<Report title="Latest banking actions" rows={data.audit}/>}
 {tab==='Risk alerts'&&<Alerts name={profile.login}/>}
 </>}</main>
}
