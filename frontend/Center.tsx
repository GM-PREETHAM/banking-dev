import {useState,useEffect,type FormEvent} from 'react'
import {Monitor, ShieldCheck, Bell, History, KeyRound} from 'lucide-react'
export type Profile={name:string,login:string,demo?:boolean,private?:boolean,details:{role:string,email_demo:string|null,mobile_demo:string|null},devices:{id:string,label:string,seen:string,current_device:boolean}[],history:{action:string,occurred_at:string}[]}
type Alert={id:number,login:string,reason:string,opened:string}
export async function post(path:string,body={}){
 const token=await fetch('/api/token').then(r=>r.json())
 const res=await fetch('/api/'+path,{method:'POST',headers:{'Content-Type':'application/json','X-CSRF-TOKEN':token.token},body:JSON.stringify(body)})
 if(!res.ok)throw Error()
 return path==='exit'?{}:res.json()
}
export function Alerts({name}:{name:string}){
 const [rows,set]=useState<Alert[]>([]),[message,tell]=useState('')
 async function refresh(){
  try{const r=await fetch('/api/alerts');if(!r.ok)throw Error();set(await r.json())}catch{tell('Cannot load alerts. Sign in again.')}
 }
 useEffect(()=>{void refresh()},[])
 return <main><div className="intro"><h1>Security inbox</h1><button onClick={refresh}>Refresh</button></div>
 <section><h2><Bell/>Open alerts</h2><p role="status">{message}</p>{!rows.length&&!message&&<small>No alerts to review.</small>}
 {rows.map(a=><div className="row" key={a.id}><div><b>{a.reason}</b><small>{a.login} · {new Date(a.opened).toLocaleString('en-IN')}</small></div>
 {a.login===name?<small>Independent review required</small>:<button onClick={async()=>{try{await post('review',{id:a.id});await refresh()}catch{tell('Review failed. Refresh to retry.')}}}>Mark reviewed</button>}</div>)}</section></main>
}
export function Center({profile,load,save,online}:{online:boolean,profile:Profile,load:()=>Promise<void>,save:(key:string)=>void}){
 const [channel,change]=useState('email'),[sent,stage]=useState(false),[msg,tell]=useState(''),[busy,wait]=useState(false)
 async function act(path:string,data:object){
  wait(true);tell('')
  try{
   const r=await post(path,data)
   if(r.error){tell(r.error);stage(false);return}
   if(r.recovery)save(r.recovery)
   stage(path==='contact')
   if(path==='confirm')tell('Code confirmed.')
   if(path==='revoke')tell('Session list updated.')
   await load()
  }catch{tell('Action failed. Refresh and try again.')}
  finally{wait(false)}
 }
 function submit(e:FormEvent<HTMLFormElement>,path:string){
  e.preventDefault()
  void act(path,{...Object.fromEntries(new FormData(e.currentTarget)),channel})
  e.currentTarget.reset()
 }
 return <main className="center"><div className="intro"><h1>Account security</h1><span>{profile.login} · {profile.details.role}</span></div>
 {msg&&<p role="status">{msg}</p>}
 <div className="grid"><div><section><h2><Monitor/>Active sessions</h2>
 {profile.devices.map(d=><div className="row" key={d.id}><div><b>{d.label}</b><small>{new Date(d.seen).toLocaleString('en-IN')}</small></div>{d.current_device?<b className="credit">This device</b>:<button disabled={busy} onClick={()=>act('revoke',{id:d.id})}>Sign out device</button>}</div>)}</section>
 <section><h2><History/>Recent security activity</h2>{profile.history.map((event,i)=><div key={i} className="row">{event.action}<small>{new Date(event.occurred_at).toLocaleString('en-IN')}</small></div>)}</section></div>
 <div>{!online&&<section><h2><ShieldCheck/>Contact verification</h2><p>Codes are saved to a file on this computer</p><small>{profile.details.email_demo||'Email pending'} · {profile.details.mobile_demo||'Mobile pending'}</small>
 <form key={channel+sent} onSubmit={e=>submit(e,sent?'confirm':'contact')}>
 {sent?<><label>Enter the code from banking-dev/.tools/code-{channel}.txt within 2 minutes<input name="code" required pattern="[0-9]{6}" inputMode="numeric"/></label></>:<>
 <label>Channel<select value={channel} onChange={e=>change(e.target.value)}><option value="email">Email</option><option value="mobile">Mobile</option></select></label>
 <label>{channel==='email'?'Address ending in @example.test':'Number starting with 00000'}<input required name="address" placeholder={channel==='email'?'name@example.test':'0000012345'}/></label></>}
 <button className="primary" disabled={busy}>{sent?'Confirm code':'Create local code'}</button>{sent&&<button type="button" onClick={()=>stage(false)}>Cancel</button>}</form></section>}
 <section><h2><KeyRound/>Replace recovery key</h2><small>Your previous key will stop working.</small><form onSubmit={e=>submit(e,'recovery')}><label>Fresh authenticator code<input required pattern="[0-9]{6}" name="code" inputMode="numeric"/></label><button className="primary" disabled={busy}>Generate new key</button></form></section></div></div></main>
}
