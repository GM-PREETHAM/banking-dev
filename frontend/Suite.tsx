import {useEffect,useState,type ReactNode} from 'react'
import {RefreshCw,Wallet,Eye,EyeOff} from 'lucide-react'
import Kyc from './Kyc'
import {Alerts,post} from './Center'
import Flow from './Flow'
import Payees,{type Payee} from './Payees'
import {downloadStatement} from './statement'
import './suite.css'
export type Account={account_number:string,kind:string,status:string,display_name:string,balance:number}
type Order={id:string,source:string,operation:string,amount:number,state:string,maturity:string,paid:number,target:string,ready:boolean,rate:number,interest:number}
export type Entry={id:number,ledger:string,other:string,posted:string,memo:string,delta:number,ref:string}
type Row=Record<string,string|number>
type Data={verified:boolean,accounts:Account[],orders:Order[],entries:Entry[],totals:Row[],trial:Row[],users:Row[],audit:Row[],payees?:Payee[],rates?:Record<string,number>}
type Command={action:string,source?:string,target?:string,amount?:string,ref?:string,name?:string}
const cash=(n:number)=>new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR'}).format(n)
function Report({title,rows,children}:{title:string,rows:Row[],children?:ReactNode}){
 const fields=Object.keys(rows[0]||{})
 return <section><div className="line"><h2>{title}</h2>{!!rows.length&&<div className="actions">{children}<a download={title+'.csv'} href={'data:text/csv;charset=utf-8,'+encodeURIComponent([fields,...rows.map(r=>fields.map(k=>String(r[k]).replace(/^[=+@-](?=\D)/,"'$&")))].map(r=>r.map(v=>'"'+v.replaceAll('"','""')+'"').join(',')).join('\r\n'))}>Export CSV</a></div>}</div>
 <div className="scroll"><table><thead><tr>{fields.map(f=><th key={f}>{f}</th>)}</tr></thead><tbody>{rows.map((r,i)=><tr key={i}>{fields.map(f=><td key={f}>{r[f]}</td>)}</tr>)}</tbody></table></div>{!rows.length&&<small>No records yet.</small>}</section>
}
export default function Suite({name,role,children}:{name:string,role:string,children:ReactNode}){
 const staff=role==='STAFF',admin=role==='ADMIN'
 const [data,set]=useState<Data>(),[message,tell]=useState(''),[busy,wait]=useState(false),[hidden,hide]=useState(false)
 const [pending,confirm]=useState<(Command&{key:string})>(),[query,search]=useState(''),[op,choose]=useState('Deposit'),[to,recipient]=useState('')
 const tabs=admin?['Reports','Risk alerts','Activity']:staff?['Accounts','Requests','Verification']:['Overview','Payments','Products','Statement','Profile']
 const [tab,select]=useState(tabs[0])
 async function load(){
  const r=await fetch('/api/bank')
  if(!r.ok)throw Error()
  set(await r.json())
 }
 function refresh(){tell('');void load().catch(()=>tell('Refresh failed. Please sign in again.'))}
 useEffect(refresh,[])
 function ask(c:Command){tell('');confirm({...c,key:crypto.randomUUID()})}
 async function submit(code:string){
  wait(true)
  try{
   const result=await post('bank',{...pending,code})
   confirm(undefined)
   tell(result.error||'Saved · '+pending?.action)
   await load()
  }catch{tell('Connection interrupted. Refresh and check activity before retrying.')}
  finally{wait(false)}
 }
 /** What the customer pays or receives when a product is settled, including interest. */
 const payoff=(o:Order)=>((o.operation==='RD'?3:1)*o.amount+(o.interest||0)).toFixed(2)
 const active=data?.accounts?.filter(a=>a.status==='active')||[]
 const button=(action:string,c:Omit<Command,'action'>={})=><button type="button" key={action} onClick={()=>ask({action,...c})}>{action}</button>
 const accounts=<section><h2>{staff?'Branch accounts':'Your accounts'}</h2>
 {staff&&<input value={query} placeholder="Search name or account" aria-label="Search accounts" onChange={e=>search(e.target.value)}/>}
 {data?.accounts?.filter(a=>(a.display_name+a.account_number).toLowerCase().includes(query.toLowerCase())).map(a=>{
 const source=a.account_number
 return <div className="row" key={source}><div><b>{a.kind} · {source}</b><small>{staff?a.display_name+' · ':''}{a.status}</small></div><b>{hidden?'••••':cash(a.balance)}</b>
 {staff&&<div className="actions">{(a.status==='pending'?['Activate']:a.status==='active'?['Freeze','Close']:a.status==='frozen'?['Unfreeze']:[]).map(x=>button(x,{source}))}</div>}</div>})}
 {!data?.accounts?.length&&<p>No accounts yet.</p>}
 {!staff&&(data?.verified?<div className="actions">{['Savings','Current'].filter(kind=>!data.accounts.some(a=>a.kind===kind&&a.status!=='closed')).map(kind=><button key={kind} onClick={()=>ask({action:'Open',target:kind})}>Open {kind}</button>)}</div>:<button onClick={()=>select('Profile')}>Complete verification first</button>)}</section>
 const orders=<section><h2>{staff?'Cash and loan approvals':'Requests and products'}</h2>
 {data?.orders?.map(o=><div className="row" key={o.id}><div><b>{o.operation} · {cash(o.amount)}</b><small>{o.source} {o.target&&'→ '+o.target} · {o.state}</small>
 {o.maturity&&<small>Due {o.maturity} {o.operation==='RD'&&' · '+o.paid+'/3 paid'}</small>}
 {o.rate>0&&['pending','approved'].includes(o.state)&&<small>{o.rate}% a year{o.state==='approved'&&' · Interest '+cash(o.interest)+(o.operation==='Loan'?' so far':' at maturity')}</small>}</div>
 {staff&&o.state==='pending'&&['Approve','Decline'].map(x=>button(x,{ref:o.id,source:o.source,amount:String(o.amount)}))}
 {!staff&&o.state==='approved'&&o.maturity&&button(o.operation==='Loan'?'Repay':o.operation==='RD'&&o.paid<3?'Installment':'Collect',{ref:o.id,source:o.source,amount:o.operation==='RD'&&o.paid<3?String(o.amount):payoff(o)})}</div>)}
 {!data?.orders?.length&&<p>No requests yet.</p>}</section>
 return <main className="suite">
 <div className="intro"><div><small>AROHA · {role} / SIMULATED INR</small><h1>{admin?'Administration':staff?'Branch overview':'Welcome back, '+name}</h1></div><button aria-label="Refresh banking" onClick={refresh}><RefreshCw size={18}/> Refresh</button></div>
 <div className="banktabs">{tabs.map(t=><button key={t} aria-pressed={tab===t} onClick={()=>{select(t);tell('');search('');choose(t==='Products'?'Loan':'Deposit');refresh()}}>{t}</button>)}</div>
 {message&&<p role="status">{message}</p>}
 {pending&&<dialog open aria-label="Confirm request" ref={el=>{if(el&&!el.matches(':modal')){el.close();el.showModal()}}} onCancel={e=>{e.preventDefault();if(!busy)confirm(undefined)}}>
 <form onSubmit={e=>{e.preventDefault();void submit(String(new FormData(e.currentTarget).get('code')||''))}}>
 <h2>Confirm {pending.action}</h2><p>{pending.amount&&cash(Number(pending.amount))+' · '}{pending.name&&pending.name+' · '}Demo only</p>
 <div>{pending.source} {pending.target&&'→ '+pending.target}</div><small>{pending.ref}</small>
 {['Withdrawal','Transfer'].includes(pending.action)&&<label>Fresh authenticator code<input autoFocus name="code" required pattern="[0-9]{6}" inputMode="numeric"/></label>}
 <button disabled={busy} className="primary">Confirm request</button><button type="button" disabled={busy} onClick={()=>confirm(undefined)}>Cancel</button></form></dialog>}
 {data&&<>
 {tab==='Overview'&&<div className="grid"><div><article><h2><Wallet/>Active balance<button aria-label="Toggle balance" onClick={()=>hide(!hidden)}>{hidden?<EyeOff/>:<Eye/>}</button></h2><div className="total">{hidden?'••••':cash(active.reduce((s,a)=>s+a.balance,0))}</div>Bengaluru Central · {active.length} active</article>{accounts}{!hidden&&<Flow entries={data.entries} own={data.accounts.map(a=>a.account_number)}/>}</div><aside>{children}</aside></div>}
 {tab==='Accounts'&&accounts}
 {tab==='Requests'&&orders}
 {['Profile','Verification'].includes(tab)&&<Kyc staff={staff}/>}
 {['Payments','Products'].includes(tab)&&<div className="grid" key={tab}><section><h2>{tab}</h2>
 <form onSubmit={e=>{e.preventDefault();ask({action:op,...Object.fromEntries(new FormData(e.currentTarget))})}}>
 <label>Operation<select value={op} onChange={e=>choose(e.target.value)}>{(tab==='Payments'?['Deposit','Withdrawal','Transfer']:['Loan','FD','RD']).map(x=><option key={x}>{x}</option>)}</select></label>
 <label>Account<select required name="source">{active.map(a=><option key={a.account_number} value={a.account_number}>{a.kind} · {a.account_number}</option>)}</select></label>
 {op==='Transfer'&&<label>Recipient account<input required name="target" pattern="[0-9]{12}" inputMode="numeric" list="payees" value={to} onChange={e=>recipient(e.target.value)}/><datalist id="payees">{data.payees?.map(p=><option key={p.id} value={p.account_number}>{p.nickname}</option>)}</datalist></label>}
 <label>Amount in INR<input required name="amount" inputMode="decimal" placeholder="0.00"/></label>
 <p>{tab==='Products'?'90 days · '+(data.rates?.[op]??0)+'% simple interest a year':'Local simulation only'}</p>
 <small>{op==='RD'?'Three equal payments on days 0, 30 and 60. Collect after day 90.':op==='FD'?'Funds locked until maturity.':op==='Transfer'?'Immediate internal transfer.':op==='Loan'?'Staff approval required. Repay in full at any time, with interest for the days held.':'Staff approval required. No physical cash.'}</small>
 <button className="primary" disabled={!active.length}>{active.length?'Review request':'Active account required'}</button></form></section><div>{tab==='Payments'&&data.verified&&<Payees payees={data.payees||[]} onPay={account=>{choose('Transfer');recipient(account)}} onSave={(name,target)=>ask({action:'Save payee',name,target})} onRemove={p=>ask({action:'Remove payee',ref:p.id,name:p.nickname})}/>}{orders}</div></div>}
 {tab==='Statement'&&<Report title="Account statement · INR" rows={data.entries.map(e=>({date:e.posted,account:e.ledger,description:e.memo,other:e.other,amount:e.delta,reference:e.ref}))}><button type="button" onClick={()=>void downloadStatement(name,data.accounts,data.entries).catch(()=>tell('Could not create the PDF. Please try again.'))}>Download PDF</button></Report>}
 {tab==='Reports'&&<><Report title="Transaction volume · INR" rows={data.totals}/><Report title="Trial balance · INR" rows={data.trial}/><Report title="Registered users" rows={data.users}/></>}
 {tab==='Activity'&&<Report title="Latest banking actions" rows={data.audit}/>}
 {tab==='Risk alerts'&&<Alerts name={name}/>}
 </>}<footer>Local sandbox · No real payments or credit</footer></main>
}
