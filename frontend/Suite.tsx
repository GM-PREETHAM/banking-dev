import {useEffect,useState,type ReactNode} from 'react'
import {Bell,RefreshCw,Wallet,Eye,EyeOff} from 'lucide-react'
import Kyc from './Kyc'
import {Alerts,post} from './Center'
import Flow from './Flow'
import Notices from './Notices'
import Orders from './Orders'
import Payees from './Payees'
import Receipt from './Receipt'
import Report from './Report'
import Schedules from './Schedules'
import Statement from './StatementPage'
import {DayClose,Reversals} from './DayClose'
import {cash,empty,showDay,type Command,type Data,type Order} from './types'
import './suite.css'
const TABS:Record<string,string[]>={
 ADMIN:['Reports','End of day','Reversals','Risk alerts','Activity'],
 STAFF:['Accounts','Requests','Verification'],
 CUSTOMER:['Overview','Payments','Products','Statement','Profile']}
const NEEDS_CODE=['Withdrawal','Transfer','Schedule payment']
const HINTS:Record<string,string>={
 Deposit:'Staff approval required. No physical cash.',
 Withdrawal:'Staff approval required. The money is held until then. Up to ₹1,00,000 a day.',
 Transfer:'Up to ₹2,00,000 a day. ₹50,000 or more to someone else waits for staff approval. New recipients can receive ₹10,000 a day until the business day after you save them.',
 Loan:'Staff approval required. EMIs are collected each month. A missed EMI adds a ₹100 late fee. You can repay early.',
 FD:'Funds locked until maturity, then paid into your account with interest.',
 RD:'Three equal payments on days 0, 30 and 60, collected automatically. Paid out after day 90.'}
/** An estimate for the form. The server calculates the real repayment plan. */
function emi(amount:number,rate:number,months:number){
 const r=rate/1200,growth=(1+r)**months
 return amount>=1000&&r>0?amount*r*growth/(growth-1):0
}
export default function Suite({name,role,demo,children}:{name:string,role:string,demo:boolean,children:ReactNode}){
 const staff=role==='STAFF',admin=role==='ADMIN',customer=!staff&&!admin
 const [loaded,set]=useState<Data>(),[message,tell]=useState(''),[busy,wait]=useState(false),[hidden,hide]=useState(false)
 const [pending,confirm]=useState<(Command&{key:string})>(),[query,search]=useState(''),[op,choose]=useState('Deposit'),[to,recipient]=useState('')
 const [receipt,open]=useState<Order>(),[bell,ring]=useState(false),[monthly,estimate]=useState(0)
 const tabs=TABS[role]||TABS.CUSTOMER
 const [tab,select]=useState(tabs[0])
 const data=loaded||empty
 async function load(){
  const r=await fetch('/api/bank')
  if(!r.ok)throw Error()
  set({...empty,...await r.json()})
 }
 function refresh(){tell('');void load().catch(()=>tell('Refresh failed. Please sign in again.'))}
 useEffect(refresh,[])
 function ask(c:Command){tell('');confirm({...c,key:crypto.randomUUID()})}
 async function submit(values:Record<string,FormDataEntryValue>){
  wait(true)
  try{
   const result=await post('bank',{...pending,...values})
   confirm(undefined)
   tell(result.error||'Saved · '+pending?.action)
   await load()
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
 {customer&&(data.verified?<div className="actions">{['Savings','Current'].filter(kind=>!data.accounts.some(a=>a.kind===kind&&a.status!=='closed')).map(kind=><button key={kind} onClick={()=>ask({action:'Open',target:kind})}>Open {kind}</button>)}</div>:<button onClick={()=>select('Profile')}>Complete verification first</button>)}</section>
 const orders=<Orders orders={data.orders} staff={staff} installments={data.installments} ask={ask} onReceipt={open}/>
 const form=<section><h2>{tab}</h2>
 <form onChange={e=>{const f=new FormData(e.currentTarget);estimate(emi(Number(f.get('amount')),data.rates.Loan||0,Number(f.get('term'))||3))}}
 onSubmit={e=>{e.preventDefault();ask({action:op,...Object.fromEntries(new FormData(e.currentTarget))})}}>
 <label>Operation<select value={op} onChange={e=>choose(e.target.value)}>{(tab==='Payments'?['Deposit','Withdrawal','Transfer']:['Loan','FD','RD']).map(x=><option key={x}>{x}</option>)}</select></label>
 <label>Account<select required name="source">{active.map(a=><option key={a.account_number} value={a.account_number}>{a.kind} · {a.account_number}</option>)}</select></label>
 {op==='Transfer'&&<label>Recipient account<input required name="target" pattern="[0-9]{12}" inputMode="numeric" list="payees" value={to} onChange={e=>recipient(e.target.value)}/><datalist id="payees">{data.payees.map(p=><option key={p.id} value={p.account_number}>{p.nickname}</option>)}</datalist></label>}
 <label>Amount in INR<input required name="amount" inputMode="decimal" placeholder="0.00"/></label>
 {op==='Loan'&&<label>Repay over<select name="term">{[3,6,12].map(n=><option key={n} value={n}>{n} months</option>)}</select></label>}
 <p>{tab==='Payments'?'Simulation only':op==='Loan'?(data.rates.Loan??0)+'% a year'+(monthly?' · About '+cash(monthly)+' a month':''):'90 days · '+(data.rates[op]??0)+'% simple interest a year'}</p>
 <small>{HINTS[op]}</small>
 <button className="primary" disabled={!active.length}>{active.length?'Review request':'Active account required'}</button></form></section>
 return <main className="suite">
 <div className="intro"><div><small>AROHA LEDGER · {role} / SIMULATED INR{data.today&&' · '+showDay(data.today)}</small><h1>{admin?'Administration':staff?'Branch overview':'Welcome back, '+name}</h1></div>
 <div className="actions">{customer&&<button type="button" aria-label="Notifications" aria-expanded={bell} onClick={()=>void toggleBell()}><Bell size={18}/>{!bell&&unseen>0&&<span className="count">{unseen}</span>}</button>}
 <button aria-label="Refresh banking" onClick={refresh}><RefreshCw size={18}/> Refresh</button></div></div>
 <div className="banktabs">{tabs.map(t=><button key={t} aria-pressed={tab===t} onClick={()=>{select(t);tell('');search('');estimate(0);choose(t==='Products'?'Loan':'Deposit');refresh()}}>{t}</button>)}</div>
 {message&&<p role="status">{message}</p>}
 {bell&&<Notices notices={data.notices}/>}
 {receipt&&<Receipt order={receipt} close={()=>open(undefined)}/>}
 {pending&&<dialog open aria-label="Confirm request" ref={el=>{if(el&&!el.matches(':modal')){el.close();el.showModal()}}} onCancel={e=>{e.preventDefault();if(!busy)confirm(undefined)}}>
 <form onSubmit={e=>{e.preventDefault();void submit(Object.fromEntries(new FormData(e.currentTarget)))}}>
 <h2>Confirm {pending.action}</h2><p>{pending.amount&&cash(Number(pending.amount))+' · '}{pending.name&&pending.name+' · '}Demo only</p>
 <div>{pending.source} {pending.target&&'→ '+pending.target}</div>
 {pending.action==='End of day'&&<div>Close {pending.term==='1'?'1 day':pending.term+' days'} for everyone in this bank.</div>}
 {pending.action==='Schedule payment'&&<div>{pending.every==='Once'?'One payment':pending.term+' payments, one every '+pending.every?.toLowerCase()} from {showDay(pending.start)}</div>}
 {pending.action==='Reverse'&&<label>Reason<input autoFocus name="name" required minLength={4} maxLength={200} placeholder="Why should this be reversed?"/></label>}
 {!demo&&NEEDS_CODE.includes(pending.action)&&<label>Fresh authenticator code<input autoFocus name="code" required pattern="[0-9]{6}" inputMode="numeric"/></label>}
 <button disabled={busy} className="primary">Confirm request</button><button type="button" disabled={busy} onClick={()=>confirm(undefined)}>Cancel</button></form></dialog>}
 {!loaded&&!message&&<p role="status">Loading…</p>}
 {loaded&&<>
 {tab==='Overview'&&<div className="grid"><div><article><h2><Wallet/>Active balance<button aria-label="Toggle balance" onClick={()=>hide(!hidden)}>{hidden?<EyeOff/>:<Eye/>}</button></h2><div className="total">{hidden?'••••':cash(balance)}</div>{!hidden&&available<balance&&'Available '+cash(available)+' · '}Bengaluru Central · {active.length} active</article>{accounts}
 {!hidden&&<Flow entries={data.entries} own={data.accounts.map(a=>a.account_number)} today={data.today}/>}</div><aside>{children}</aside></div>}
 {tab==='Accounts'&&accounts}
 {tab==='Requests'&&orders}
 {['Profile','Verification'].includes(tab)&&<Kyc staff={staff}/>}
 {tab==='Payments'&&<div className="grid" key={tab}><div>{form}{data.verified&&<Schedules schedules={data.schedules} accounts={active} payees={data.payees} today={data.today} ask={ask}/>}</div>
 <div>{data.verified&&<Payees payees={data.payees} onPay={account=>{choose('Transfer');recipient(account)}} onSave={(name,target)=>ask({action:'Save payee',name,target})} onRemove={p=>ask({action:'Remove payee',ref:p.id,name:p.nickname})}/>}{orders}</div></div>}
 {tab==='Products'&&<div className="grid" key={tab}>{form}<div>{orders}</div></div>}
 {tab==='Statement'&&<Statement login={name} accounts={data.accounts} entries={data.entries} orders={data.orders}/>}
 {tab==='Reports'&&<><Report title="Transaction volume · INR" rows={data.totals}/><Report title="Trial balance · INR" rows={data.trial}/><Report title="Registered users" rows={data.users}/></>}
 {tab==='End of day'&&<DayClose today={data.today} checks={data.checks} closes={data.closes} ask={ask}/>}
 {tab==='Reversals'&&<Reversals reversals={data.reversals} ask={ask}/>}
 {tab==='Activity'&&<Report title="Latest banking actions" rows={data.audit}/>}
 {tab==='Risk alerts'&&<Alerts name={name}/>}
 </>}<footer>Sandbox · No real payments or credit</footer></main>
}
