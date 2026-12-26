import {useState} from 'react'
import {post} from './Center'
const ROLES=[['CUSTOMER','customer','Move money, take a loan and read statements'],['STAFF','staff','Approve requests, accounts and new customers'],['ADMIN','admin','Close the business day and check the books']]
/** Shown on every page of the online demo. */
export function Banner(){
 return <div className="demobar" role="note"><b>Demo, not a real bank.</b> All money and people are made up. Do not enter real details. Everything resets each day at 4 am India time.</div>
}
async function enter(role:string,fail:(message:string)=>void){
 try{
  const result=await post('demo',{role})
  if(result.error)fail(result.error);else location.reload()
 }catch{fail('Could not open the demo. Please try again.')}
}
export function TryDemo(){
 const [busy,wait]=useState(false),[error,warn]=useState('')
 return <><h1>Try the demo</h1><p>No sign-up needed. Pick a role to start.</p>
 {ROLES.map(([role,name,text])=><button key={role} className="try" disabled={busy} onClick={()=>{wait(true);warn('');void enter(role,m=>{warn(m);wait(false)})}}><b>Try as {name}</b><small>{text}</small></button>)}
 {error&&<p role="alert">{error}</p>}
 <small>You can switch roles at any time. Other visitors share the same accounts, so you may see their changes.</small></>
}
export function SwitchRole({role}:{role:string}){
 const [error,warn]=useState('')
 return <><label className="switchrole">Viewing as<select aria-label="Viewing as" value={role} onChange={e=>void enter(e.target.value,warn)}>{ROLES.map(([r,name])=><option key={r} value={r}>{name[0].toUpperCase()+name.slice(1)}</option>)}</select></label>{error&&<small role="alert">{error}</small>}</>
}
