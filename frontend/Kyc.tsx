import {useEffect,useState,type FormEvent} from 'react'
import {ContactRound,RefreshCw,ChevronDown} from 'lucide-react'
import {post} from './Center'
type Case={id:string,customer_id:string,full_name:string,birth_date:string,address:string,pin:string,evidence:string,submitted:string,state:string,note:string}
const label:Record<string,string>={pending:'Awaiting review',verified:'Verified',rejected:'Changes requested'}
export default function Kyc({staff}:{staff:boolean}){
 const [rows,set]=useState<Case[]>([]),[busy,wait]=useState(true),[error,warn]=useState(''),[query,search]=useState('')
 const route=staff?'cases':'kyc'
 async function refresh(){
  wait(true);warn('')
  try{
   const res=await fetch('/api/'+route)
   if(!res.ok)throw Error()
   set((await res.json()).map((c:Case)=>({...c,birth_date:String(c.birth_date).slice(0,10)})))
  }catch{warn('Cannot load profiles. Try refreshing or signing in again.')}
  finally{wait(false)}
 }
 useEffect(()=>{void refresh()},[route])
 async function send(e:FormEvent<HTMLFormElement>){
  e.preventDefault()
  const data=Object.fromEntries(new FormData(e.currentTarget))
  const state=(e.nativeEvent as SubmitEvent).submitter?.getAttribute('value')
  wait(true);warn('')
  try{
   const result=await post(route,staff?{...data,state}:{...data,consent:data.consent==='on'})
   if(result.error)warn(result.error)
   else await refresh()
  }catch{warn('Could not save. Refresh to check the latest status.')}
  finally{wait(false)}
 }
 const last=rows[0]
 return <section className="kyc">
 <div className="line"><h2><ContactRound/>{staff?'KYC review queue':'Identity verification'}</h2>
 <button aria-label="Refresh verification" disabled={busy} onClick={refresh}><RefreshCw size={17}/></button></div>
 <small>Use made-up details. Aadhaar, PAN and document numbers are never asked for, so do not enter them.</small>
 {error&&<p role="alert">{error}</p>}
 {staff?<><label>Search customers<input type="search" value={query} placeholder="Name or customer ID" onChange={e=>search(e.target.value)}/></label>
 <p>{rows.length} pending</p>
 {rows.filter(c=>(c.full_name+c.customer_id).toLowerCase().includes(query.trim().toLowerCase())).map(c=><details key={c.id}>
 <summary>{c.full_name} · {c.pin}</summary>
 <small>Customer ID · {c.customer_id}</small>
 <p>{c.evidence} · Born {c.birth_date}</p><div>{c.address} · {c.pin}</div>
 <form onSubmit={send}><input type="hidden" name="id" value={c.id}/>
 <label>Feedback for customer<input name="note" maxLength={200} placeholder="Required for changes"/></label>
 <div className="line"><button disabled={busy} value="rejected">Request changes</button><button disabled={busy} className="primary" value="verified">Approve profile</button></div></form></details>)}</>:
 <details key={last?.id||'new'} open={last?.state==='rejected'}>
 <summary>{last?label[last.state]:'Complete your profile'} <ChevronDown size={16}/></summary>
 {last&&<><small>Customer ID · {last.customer_id}</small><p>{last.full_name} · {last.evidence}</p><div>{last.birth_date} · {last.address} · {last.pin}</div>{last.note&&<p>Staff feedback · {last.note}</p>}</>}
 {(!last||last.state==='rejected')&&<form onSubmit={send}>
 <label>Full name<input name="name" required minLength={2} maxLength={80} defaultValue={last?.full_name} placeholder="Ananya Rao"/></label>
 <label>Date of birth<input name="dob" type="date" required min="1900-01-01" max={new Date().toISOString().slice(0,10)} defaultValue={last?.birth_date}/></label>
 <label>Residential address<input name="address" required minLength={6} maxLength={160} defaultValue={last?.address} placeholder="12 Sample Road, Bengaluru"/></label>
 <label>Postal PIN<input name="pin" required inputMode="numeric" pattern="[1-9][0-9]{5}" maxLength={6} defaultValue={last?.pin} placeholder="560001"/></label>
 <label>Document type<select name="evidence" defaultValue={last?.evidence}><option>Passport</option><option>Voter ID</option></select></label>
 <label><input type="checkbox" required name="consent"/> I confirm I have not entered any real ID numbers.</label>
 <button className="primary" disabled={busy}>Submit for review</button></form>}
 {rows.map(c=><small key={c.id}>{new Date(c.submitted).toLocaleString('en-IN')} · {label[c.state]}</small>)}</details>}
 </section>
}

