import {useState} from 'react'
import {asDate,cash,showDay,type Account,type Ask,type Payee,type Schedule} from './types'
const often:Record<string,string>={Once:'Once',Week:'Every week',Month:'Every month'}
type Props={schedules:Schedule[],accounts:Account[],payees:Payee[],today:string,ask:Ask}
export default function Schedules({schedules,accounts,payees,today,ask}:Props){
 const [every,choose]=useState('Month')
 const tomorrow=today?new Date(asDate(today).getTime()+36*3600000).toLocaleDateString('en-CA'):undefined
 return <section><h2>Scheduled payments</h2>
 {schedules.map(s=><div className="row" key={s.id}><div><b>{cash(s.amount)} · {often[s.every]}</b><small>{s.source} → {payees.find(p=>p.account_number===s.target)?.nickname||s.target}</small><small>Next {showDay(s.next_date)} · {s.done} of {s.times} done</small></div>
 <div className="actions"><button type="button" onClick={()=>ask({action:'Cancel schedule',ref:s.id,amount:String(s.amount)})}>Cancel payment</button></div></div>)}
 {!schedules.length&&<small>Set up rent, savings or any regular payment. It is sent automatically on the day.</small>}
 <details><summary>Schedule a payment</summary><form onSubmit={e=>{e.preventDefault();const f=Object.fromEntries(new FormData(e.currentTarget)) as Record<string,string>;ask({action:'Schedule payment',...f})}}>
 <label>From<select name="source" required>{accounts.map(a=><option key={a.account_number} value={a.account_number}>{a.kind} · {a.account_number}</option>)}</select></label>
 <label>To<select name="target" required>{payees.map(p=><option key={p.id} value={p.account_number} disabled={p.trusted===false}>{p.nickname}{p.trusted===false?' (from next business day)':''}</option>)}
 {accounts.map(a=><option key={a.account_number} value={a.account_number}>My {a.kind} · {a.account_number}</option>)}</select></label>
 <label>Amount<input name="amount" required inputMode="decimal" placeholder="0.00"/></label>
 <label>How often<select name="every" value={every} onChange={e=>choose(e.target.value)}>{Object.keys(often).map(k=><option key={k} value={k}>{often[k]}</option>)}</select></label>
 {every!=='Once'&&<label>Number of payments<input name="term" type="number" min={1} max={24} defaultValue={6} required/></label>}
 <label>First payment<input name="start" type="date" min={tomorrow} defaultValue={tomorrow} required/></label>
 <button className="primary" disabled={!accounts.length}>Review schedule</button></form></details></section>
}
