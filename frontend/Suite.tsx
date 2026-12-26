import {useEffect,useState,type ReactNode} from 'react'
import {RefreshCw,Wallet,Eye,EyeOff} from 'lucide-react'
import Kyc from './Kyc'
import {Alerts,post} from './Center'
import './suite.css'
type Account={account_number:string,kind:string,status:string,display_name:string,balance:number}
type Order={id:string,source:string,operation:string,amount:number,state:string,maturity:string,paid:number,target:string,ready:boolean}
type Entry={id:number,ledger:string,other:string,posted:string,memo:string,delta:number,ref:string}
type Row=Record<string,string|number>
type Data={verified:boolean,accounts:Account[],orders:Order[],entries:Entry[],totals:Row[],trial:Row[],users:Row[],audit:Row[]}
type Command={action:string,source?:string,target?:string,amount?:string,ref?:string}
const cash=(n:number)=>new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR'}).format(n)
function Report({title,rows}:{title:string,rows:Row[]}){
 const fields=Object.keys(rows[0]||{})
 return <section><div className="line"><h2>{title}</h2>{!!rows.length&&<a download={title+'.csv'} href={'data:text/csv;charset=utf-8,'+encodeURIComponent([fields,...rows.map(r=>fields.map(k=>String(r[k]).replace(/^[=+@-](?=\D)/,"'$&")))].map(r=>r.map(v=>'"'+v.replaceAll('"','""')+'"').join(',')).join('\r\n'))}>Export CSV</a>}</div>
 <div className="scroll"><table><thead><tr>{fields.map(f=><th key={f}>{f}</th>)}</tr></thead><tbody>{rows.map((r,i)=><tr key={i}>{fields.map(f=><td key={f}>{r[f]}</td>)}</tr>)}</tbody></table></div>{!rows.length&&<small>No records yet.</small>}</section>
}
export default function Suite({name,role,children}:{name:string,role:string,children:ReactNode}){
 const staff=role==='STAFF',admin=role==='ADMIN'
 const [data,set]=useState<Data>(),[message,tell]=useState(''),[busy,wait]=useState(false),[hidden,hide]=useState(false)
 const [pending,confirm]=useState<(Command&{key:string})>(),[query,search]=useState(''),[op,choose]=useState('Deposit')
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
 {o.maturity&&<small>Due {o.maturity} {o.operation==='RD'&&' · '+o.paid+'/3 paid'}</small>}</div>
 {staff&&o.state==='pending'&&['Approve','Decline'].map(x=>button(x,{ref:o.id,source:o.source,amount:String(o.amount)}))}
 {!staff&&o.state==='approved'&&o.maturity&&button(o.operation==='Loan'?'Repay':o.operation==='RD'&&o.paid<3?'Installment':'Collect',{ref:o.id,source:o.source,amount:String(o.operation==='RD'&&o.paid===3?3*o.amount:o.amount)})}</div>)}
 {!data?.orders?.length&&<p>No requests yet.</p>}</section>
 return <main className="suite">
 <div className="intro"><div><small>AROHA · {role} / SIMULATED INR</small><h1>{admin?'Administration':staff?'Branch overview':'Welcome back, '+name}</h1></div><button aria-label="Refresh banking" onClick={refresh}><RefreshCw size={18}/> Refresh</button></div>
 <div className="banktabs">{tabs.map(t=><button key={t} aria-pressed={tab===t} onClick={()=>{select(t);tell('');search('');choose(t==='Products'?'Loan':'Deposit');refresh()}}>{t}</button>)}</div>
 {message&&<p role="status">{message}</p>}
 {pending&&<dialog open aria-label="Confirm request" ref={el=>{if(el&&!el.matches(':modal')){el.close();el.showModal()}}} onCancel={e=>{e.preventDefault();if(!busy)confirm(undefined)}}>
 <form onSubmit={e=>{e.preventDefault();void submit(String(new FormData(e.currentTarget).get('code')||''))}}>
 <h2>Confirm {pending.action}</h2><p>{pending.amount&&cash(Number(pending.amount))} · Demo only</p>
 <div>{pending.source} {pending.target&&'→ '+pending.target}</div><small>{pending.ref}</small>
 {['Withdrawal','Transfer'].includes(pending.action)&&<label>Fresh authenticator code<input autoFocus name="code" required pattern="[0-9]{6}" inputMode="numeric"/></label>}
 <button disabled={busy} className="primary">Confirm request</button><button type="button" disabled={busy} onClick={()=>confirm(undefined)}>Cancel</button></form></dialog>}
 {data&&<>
 {tab==='Overview'&&<div className="grid"><div><article><h2><Wallet/>Active balance<button aria-label="Toggle balance" onClick={()=>hide(!hidden)}>{hidden?<EyeOff/>:<Eye/>}</button></h2><div className="total">{hidden?'••••':cash(active.reduce((s,a)=>s+a.balance,0))}</div>Bengaluru Central · {active.length} active</article>{accounts}</div><aside>{children}</aside></div>}
 {tab==='Accounts'&&accounts}
 {tab==='Requests'&&orders}
 {['Profile','Verification'].includes(tab)&&<Kyc staff={staff}/>}
 {['Payments','Products'].includes(tab)&&<div className="grid"><section><h2>{tab}</h2>
 <form onSubmit={e=>{e.preventDefault();ask({action:op,...Object.fromEntries(new FormData(e.currentTarget))})}}>
 <label>Operation<select value={op} onChange={e=>choose(e.target.value)}>{(tab==='Payments'?['Deposit','Withdrawal','Transfer']:['Loan','FD','RD']).map(x=><option key={x}>{x}</option>)}</select></label>
 <label>Account<select required name="source">{active.map(a=><option key={a.account_number} value={a.account_number}>{a.kind} · {a.account_number}</option>)}</select></label>
 {op==='Transfer'&&<label>Recipient account<input required name="target" pattern="[0-9]{12}"/></label>}
 <label>Amount in INR<input required name="amount" inputMode="decimal" placeholder="0.00"/></label>
 <p>{tab==='Products'?'90 days · No interest or fees':'Local simulation only'}</p>
 <small>{op==='RD'?'Three equal payments on days 0, 30 and 60. Collect after day 90.':op==='FD'?'Funds locked until maturity.':op==='Transfer'?'Immediate internal transfer.':op==='Loan'?'Staff approval required. Repay principal in full.':'Staff approval required. No physical cash.'}</small>
 <button className="primary" disabled={!active.length}>{active.length?'Review request':'Active account required'}</button></form></section><div>{orders}</div></div>}
 {tab==='Statement'&&<Report title="Account statement · INR" rows={data.entries.map(e=>({date:e.posted,account:e.ledger,description:e.memo,other:e.other,amount:e.delta,reference:e.ref}))}/>}
 {tab==='Reports'&&<><Report title="Transaction volume · INR" rows={data.totals}/><Report title="Trial balance · INR" rows={data.trial}/><Report title="Registered users" rows={data.users}/></>}
 {tab==='Activity'&&<Report title="Latest banking actions" rows={data.audit}/>}
 {tab==='Risk alerts'&&<Alerts name={name}/>}
 </>}<footer>Local sandbox · No real payments or credit</footer></main>
}
