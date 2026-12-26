import {useState,useEffect,type ReactNode,type FormEvent} from 'react'
import {Aperture, ArrowRight, Eye, EyeOff, ShieldCheck, LockKeyhole, LogOut, History, Moon, Sun} from 'lucide-react'
import './access.css'

import Qr from './Qr'
import {Banner,SwitchRole,TryDemo} from './Demo'
import {Center,Alerts,post,type Profile} from './Center'
export function Access({children}:{children:(name:string,role:string,demo:boolean)=>ReactNode}){
 const [recover,forgot]=useState(false),[recovery,save]=useState('')
 const [profile,set]=useState<Profile|null>(null),[busy,wait]=useState(true),[register,mode]=useState(false)
 const [otp,challenge]=useState(false),[secret,key]=useState(''),[error,warn]=useState(''),[open,toggle]=useState(false)
 const [length,count]=useState(0),[history,show]=useState(false),[dark,theme]=useState(()=>{try{return localStorage.getItem('aroha-theme')==='dark'}catch{return false}}),[login,remember]=useState('')
 useEffect(()=>{try{localStorage.setItem('aroha-theme',dark?'dark':'light')}catch{/* Storage can be blocked. The theme still works for this visit. */}},[dark])
 const [online,setOnline]=useState(false),[owner,asOwner]=useState(false),[ready,settle]=useState(false)
 async function load(){
  const res=await fetch('/api/me')
  set(res.ok?await res.json():null)
 }
 useEffect(()=>{Promise.all([load(),fetch('/api/status').then(r=>r.json()).then(s=>setOnline(!!s.online))]).catch(()=>warn('Cannot reach the server.')).finally(()=>{wait(false);settle(true)})},[])
 useEffect(()=>{
  if(!profile)return
  let last=Date.now()
  const active=()=>{last=Date.now()}
  const tick=setInterval(()=>{
   if(Date.now()-last>590000){void logout();return}
   if(Date.now()-last<30000) void load().catch(()=>set(null))
  },30000)
  window.addEventListener('pointerdown',active);window.addEventListener('keydown',active)
  return ()=>{clearInterval(tick);window.removeEventListener('pointerdown',active);window.removeEventListener('keydown',active)}
 },[!!profile])
 function reset(){challenge(false);key('');toggle(false);count(0);warn('')}
 async function logout(){
  try{await post('exit');location.reload()}catch{warn('Sign-out could not be confirmed. Close this browser session.');set(null)}
 }
 async function submit(e:FormEvent<HTMLFormElement>){
  e.preventDefault();wait(true);warn('')
  const values=Object.fromEntries(new FormData(e.currentTarget))
  try{
   const result=await post(recover?'reset':otp?'verify':register?'register':'login',values)
   if(result.error){if(otp)reset();warn(result.error);return}
   if(result.recovery)save(result.recovery)
   if(recover){forgot(false);reset();return}
   if(otp){reset();await load()}
   else {challenge(true);key(result.setup||'');remember(String(values.login).trim().toLowerCase())}
  }catch{reset();warn('Connection interrupted. Please try again.')}
  finally{wait(false)}
 }
 const View=open?EyeOff:Eye
 return <div className={dark?'night':''}>{online&&<Banner/>}
 <header><nav><strong><Aperture size={33}/> Aroha Ledger</strong><div className="actions">
 <button aria-label="Toggle theme" onClick={()=>theme(!dark)}>{dark?<Sun/>:<Moon/>}</button>
 {profile&&!recovery?<>{profile.demo?<SwitchRole role={profile.details.role}/>:<button onClick={()=>show(!history)} aria-expanded={history}><History size={18}/>{history?'Overview':'Security'}</button>}<button onClick={logout}><LogOut size={18}/>Sign out</button></>:<small>{online?'Banking demo':'Personal banking'}</small>}
 </div></nav></header>
 {recovery?<section className="events"><h2>Save your recovery key</h2><p>Keep this key in a password manager. You’ll need it with your authenticator to reset your password. It appears only once.</p><code>{recovery}</code><button className="primary" onClick={()=>save('')}>I saved my key</button></section>:
 profile?history?<Center online={online} profile={profile} load={load} save={save}/>:profile.details.role==='SECURITY'?<Alerts name={profile.login}/>:children(profile.login,profile.details.role,!!profile.demo):
 <main className="entry"><div className="hero">
 <div className="tag"><ShieldCheck size={18}/> {online?'SOFTWARE DEMO':'TWO-STEP SIGN-IN'}</div>
 {online?<h1>How a bank works,<br/><em>from the inside.</em></h1>:<h1>Everyday banking,<br/><em>made personal.</em></h1>}
 <div className="introtext">{online?'A software demo with sample customers. See the same payment as a customer, a staff member and an administrator.':'Review your activity and explore exchange rates in one place.'}</div>
 <svg viewBox="0 0 600 300" aria-hidden="true"><circle cx="415" cy="145" r="104" fill="#f1c78e"/>{['#388e87','#177574','#0c515c','#053943'].map((fill,i)=><path key={i} fill={fill} d={`M0 ${100+i*46} Q160 ${-30+i*100} 315 ${155+i*38} T610 ${80+i*48}V310H0Z`}/>)}</svg>
 </div><div className="panel">
 <div className="tag"><LockKeyhole size={16}/> {online?'ONLINE DEMO':'LOCAL DEMO'}</div>
 {!ready?null:online&&!owner?<><TryDemo/><button className="switch" onClick={()=>{reset();asOwner(true)}}>Owner sign-in</button></>:<><h1>{recover?'Reset password':otp?'Verify your sign-in':register?'Create your login':'Welcome back'}</h1>
 <p>{recover?'Use your saved recovery key and a fresh authenticator code.':otp?secret?'Scan this code with your authenticator app, or type in the key below as a time-based account.':'Enter the current code from your authenticator app.':register?'Use fictional details and a unique demo password.':'Sign in to your Aroha Ledger demo account.'}</p>
 <form onSubmit={submit} key={String(otp)+register+recover}>
 {otp?<>{secret&&<><Qr login={login} secret={secret}/><code>{secret}</code></>}<label htmlFor="code">Authenticator code</label><input id="code" name="code" autoComplete="one-time-code" inputMode="numeric" required pattern="[0-9]{6}" maxLength={6} placeholder="6 digits" autoFocus/><small>{secret?'Finish within 5 minutes.':'Use a fresh code within 3 minutes.'}</small></>:<>
 <label htmlFor="login">Login ID</label><input id="login" autoComplete="username" name="login" pattern="[a-zA-Z0-9._\-]{4,40}" title="4–40 letters, numbers, periods, underscores or hyphens" required placeholder="Enter your login ID"/>
 <label htmlFor="password">{recover?'New password':'Password'}</label><div className="pass"><input id="password" name="password" required minLength={15} maxLength={128} type={open?'text':'password'} autoComplete={register||recover?'new-password':'current-password'} onChange={e=>count(e.target.value.length)} placeholder="Enter your password"/><button type="button" aria-label={open?'Hide password':'Show password'} onClick={()=>toggle(!open)}><View size={19}/></button></div>
  {recover&&<><label>Recovery key<input type="password" name="recovery" required autoComplete="off"/></label><label>Authenticator code<input name="code" required pattern="[0-9]{6}" inputMode="numeric"/></label></>}
 {register&&<><meter min={0} max={15} value={length} aria-label="Password length"/> <small>15–128 characters. You’ll need an authenticator app.</small><details><summary>{online?'Enter your owner code':'Have a staff invitation?'}</summary><label>Single-use invitation<input type="password" name="invitation" autoComplete="off"/></label></details></>}</>}
 {error&&<p role="alert">{error}</p>}
 <button disabled={busy} className="primary">{busy?'Please wait…':recover?'Reset password':otp?'Verify code':register?'Set up authenticator':'Continue'}<ArrowRight size={19}/></button>
 </form><button disabled={busy} className="switch" onClick={()=>{if(recover)forgot(false);else if(!otp)mode(!register);reset()}}>{recover?'Back to sign in':otp?'Start again':register?'Already registered? Sign in':online?'Create the owner account':'Create a demo account'}</button>{!register&&!otp&&!recover&&<button className="switch" onClick={()=>{reset();forgot(true)}}>Forgot password?</button>}
 {online&&<button className="switch" onClick={()=>{reset();forgot(false);mode(false);asOwner(false)}}>Back to the demo</button>}</>}
 </div></main>}</div>
}



