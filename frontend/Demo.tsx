import {useState,type FormEvent} from 'react'
import {post,type Profile} from './Center'
import Notice from './Notice'
const ROLES=[['CUSTOMER','customer'],['STAFF','staff'],['ADMIN','admin']]
async function enter(body:Record<string,unknown>,fail:(message:string)=>void){
 try{
  const result=await post('demo',body)
  if(result.error)fail(result.error);else location.reload()
 }catch{fail('Could not open the account. Please try again.')}
}
/** Opens a private account with a name and PIN, or shows a sample one. */
export function OpenAccount(){
 const [busy,wait]=useState(false),[error,warn]=useState('')
 const fail=(m:string)=>{warn(m);wait(false)}
 function open(e:FormEvent<HTMLFormElement>){
  e.preventDefault();warn('')
  const f=Object.fromEntries(new FormData(e.currentTarget))
  if(f.pin!==f.again){warn('The two PINs do not match.');return}
  wait(true);void enter({role:'OPEN',name:f.name,pin:f.pin},fail)
 }
 return <><h1>Open your account</h1><p>Savings and current accounts, ready in seconds.</p>
 <form onSubmit={open}><label htmlFor="name">Your name</label><input id="name" name="name" required minLength={2} maxLength={40} autoComplete="off" placeholder="Name or nickname"/>
 <div className="pair"><label>Choose a 6-digit PIN<input name="pin" type="password" required pattern="[0-9]{6}" maxLength={6} inputMode="numeric" autoComplete="new-password"/></label>
 <label>Repeat PIN<input name="again" type="password" required pattern="[0-9]{6}" maxLength={6} inputMode="numeric" autoComplete="new-password"/></label></div>
 {error&&<p role="alert">{error}</p>}
 <button className="primary" disabled={busy}>{busy?'Please wait…':'Open account'}</button></form>
 <small>Your account is private to this browser. It closes when you sign out, or at 4 am India time.</small><Notice/>
 <div className="samples"><small>Or look around a sample account with five months of history</small><div className="actions">{ROLES.map(([role,name])=><button key={role} className="chip" disabled={busy} onClick={()=>{wait(true);warn('');void enter({role},fail)}}>View as {name}</button>)}</div></div></>
}
export function SwitchRole({profile}:{profile:Profile}){
 const [error,warn]=useState('')
 return <><label className="switchrole">Viewing as<select aria-label="Viewing as" value={profile.details.role} onChange={e=>void enter({role:e.target.value},warn)}>{ROLES.map(([r,name])=><option key={r} value={r}>{name[0].toUpperCase()+name.slice(1)}</option>)}</select></label>{error&&<small role="alert">{error}</small>}</>
}
