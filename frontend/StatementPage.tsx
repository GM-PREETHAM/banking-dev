import {useState} from 'react'
import Report from './Report'
import {downloadStatement} from './statement'
import {dayOf,type Account,type Entry,type Order} from './types'
export default function Statement({login,accounts,entries,orders}:{login:string,accounts:Account[],entries:Entry[],orders:Order[]}){
 const [text,search]=useState(''),[account,pick]=useState(''),[flow,choose]=useState(''),[from,since]=useState(''),[to,until]=useState(''),[error,warn]=useState('')
 const references=new Map(orders.map(o=>[o.id,o.reference]))
 const reference=(e:Entry)=>references.get(e.ref)||e.ref
 const words=text.trim().toLowerCase()
 const rows=entries.filter(e=>(!account||e.ledger===account)&&(!flow||(flow==='in')===(e.delta>0))&&(!from||dayOf(e)>=from)&&(!to||dayOf(e)<=to)
  &&(!words||[e.memo,e.other,e.ledger,e.person||'',e.note||'',e.channel||'',reference(e),Math.abs(e.delta).toFixed(2)].some(v=>v.toLowerCase().includes(words))))
 const filtered=!!(text||account||flow||from||to)
 return <Report title="Account statement · INR" rows={rows.map(e=>({date:dayOf(e),account:e.ledger,description:e.memo,to_or_from:e.person||e.other,note:e.note||'',amount:e.delta,reference:reference(e)}))}>
 <div className="filters" role="search"><label>Search<input type="search" value={text} placeholder="Description, amount, reference" onChange={e=>search(e.target.value)}/></label>
 <label>Account<select value={account} onChange={e=>pick(e.target.value)}><option value="">All accounts</option>{accounts.map(a=><option key={a.account_number} value={a.account_number}>{a.kind} · {a.account_number}</option>)}</select></label>
 <label>Money<select value={flow} onChange={e=>choose(e.target.value)}><option value="">In and out</option><option value="in">In</option><option value="out">Out</option></select></label>
 <label>From<input type="date" value={from} onChange={e=>since(e.target.value)}/></label><label>To<input type="date" value={to} onChange={e=>until(e.target.value)}/></label></div>
 <div className="line"><small>{rows.length} of {entries.length} entries</small><div className="actions">
 {filtered&&<button type="button" onClick={()=>{search('');pick('');choose('');since('');until('')}}>Clear filters</button>}
 <button type="button" onClick={()=>void downloadStatement(login,accounts.filter(a=>!account||a.account_number===account),entries,from,to).catch(()=>warn('Could not create the PDF. Please try again.'))}>Download PDF</button></div></div>
 {error&&<p role="alert">{error}</p>}<small>The PDF uses your account and dates, and shows every entry so the balances add up.</small></Report>
}
