import {useEffect,useRef,useState,type FormEvent} from 'react'
import {ArrowRight} from 'lucide-react'
import {Code} from './Qr'
import Sheet from './Sheet'
import {AccountPicker} from './Money'
import {cash,type Account,type Ask,type Data} from './types'
/** Reads a pay ID from a scanned link such as https://site/?pay=ravi, or from plain text. */
export function payIdFrom(text:string){
 const plain=text.trim().toLowerCase()
 try{const id=new URL(text).searchParams.get('pay');if(id)return payIdFrom(id)}catch{/* Not a link */}
 const id=plain.replace(/@aroha$/,'')
 return /^[a-z0-9][a-z0-9.]{2,29}$/.test(id)?id+'@aroha':''
}
type Props={request?:boolean,start?:string,accounts:Account[],recent:{name:string,payId:string}[],ask:Ask,close:()=>void,remember:(p:{name:string,payId:string})=>void}
/** Sends or requests money. The name is always shown before an amount can be entered. */
export function SendMoney({request,start,accounts,recent,ask,close,remember}:Props){
 const [person,found]=useState<{name:string,payId:string}>(),[error,warn]=useState(''),[busy,wait]=useState(false)
 async function find(text:string){
  const id=payIdFrom(text)
  if(!id){warn('Enter a pay ID, such as ravi@aroha.');return}
  wait(true);warn('')
  try{
   const r=await fetch('/api/bank/who?id='+encodeURIComponent(id))
   if(!r.ok)throw Error()
   const who=await r.json()
   if(who.error)warn(who.error);else found(who)
  }catch{warn('Could not check that pay ID. Please try again.')}
  finally{wait(false)}
 }
 useEffect(()=>{if(start)void find(start)},[start])
 function next(e:FormEvent<HTMLFormElement>){
  e.preventDefault()
  const f=Object.fromEntries(new FormData(e.currentTarget)) as Record<string,string>
  remember(person!)
  ask({action:request?'Request money':'Pay',target:person!.payId,person:person!.name,source:f.source,amount:f.amount,note:f.note})
 }
 return <Sheet title={request?'Request money':'Send money'} close={close}>
 {!person?<><form onSubmit={e=>{e.preventDefault();void find(String(new FormData(e.currentTarget).get('id')))}}>
 <label>Pay ID<input name="id" autoFocus required defaultValue={start} autoCapitalize="none" autoComplete="off" spellCheck={false} placeholder="ravi@aroha"/></label>
 {error&&<p role="alert">{error}</p>}<button className="primary" disabled={busy}>{busy?'Checking…':'Continue'}<ArrowRight size={18}/></button></form>
 {!!recent.length&&<div className="people">{recent.map(p=><button type="button" key={p.payId} onClick={()=>void find(p.payId)}><i>{p.name[0].toUpperCase()}</i>{p.name}</button>)}</div>}</>:
 <form onSubmit={next}><div className="person"><i>{person.name[0].toUpperCase()}</i><div><b>{person.name}</b><small>{person.payId}</small></div><button type="button" onClick={()=>found(undefined)}>Change</button></div>
 <label>Amount<div className="big"><span>₹</span><input name="amount" autoFocus required inputMode="decimal" pattern="[0-9]{1,6}([.][0-9]{1,2})?" title="An amount up to 1,00,000" placeholder="0"/></div></label>
 <label>Note (optional)<input name="note" maxLength={80} placeholder="What is it for?"/></label>
 <AccountPicker accounts={accounts} label={request?'Receive in':'Pay from'}/>
 <button className="primary">{request?'Review request':'Review payment'}</button></form>}</Sheet>
}
export function Receive({data,name,close}:{data:Data,name:string,close:()=>void}){
 const [copied,done]=useState(false)
 return <Sheet title="Receive money" close={close}><div className="receive"><b>{name}</b>
 <Code label="Your payment QR code" text={location.origin+'/?pay='+data.payId.replace('@aroha','')}/><b className="payid">{data.payId}</b>
 <small>Anyone with an Aroha account can scan this or type your pay ID. Money arrives in your savings account.</small>
 <button className="primary" type="button" onClick={()=>void navigator.clipboard.writeText(data.payId).then(()=>done(true)).catch(()=>{})}>{copied?'Copied':'Copy pay ID'}</button></div></Sheet>
}
/** Reads a QR code with the camera, or from a picture. Nothing leaves the device. */
export function Scan({found,type,close}:{found:(id:string)=>void,type:()=>void,close:()=>void}){
 const video=useRef<HTMLVideoElement>(null),[message,tell]=useState('Point the camera at a payment QR code.')
 useEffect(()=>{
  let stream:MediaStream|undefined,timer=0,over=false
  void (async()=>{
   try{
    const {default:read}=await import('jsqr')
    stream=await navigator.mediaDevices.getUserMedia({video:{facingMode:'environment'}})
    if(over){stream.getTracks().forEach(t=>t.stop());return}
    const v=video.current!,canvas=document.createElement('canvas'),pen=canvas.getContext('2d',{willReadFrequently:true})!
    v.srcObject=stream;await v.play()
    timer=window.setInterval(()=>{
     if(!v.videoWidth)return
     const scale=Math.min(1,640/v.videoWidth)
     canvas.width=v.videoWidth*scale;canvas.height=v.videoHeight*scale
     pen.drawImage(v,0,0,canvas.width,canvas.height)
     const code=read(pen.getImageData(0,0,canvas.width,canvas.height).data,canvas.width,canvas.height)
     if(!code)return
     const id=payIdFrom(code.data)
     if(id)found(id);else tell('That is not an Aroha payment code.')
    },200)
   }catch{if(!over)tell('The camera is not available. Choose a picture of the code, or type the pay ID.')}
  })()
  return ()=>{over=true;clearInterval(timer);stream?.getTracks().forEach(t=>t.stop())}
 },[])
 async function picture(file?:File){
  if(!file)return
  try{
   const {default:read}=await import('jsqr'),image=await createImageBitmap(file),scale=Math.min(1,1200/Math.max(image.width,image.height))
   const canvas=document.createElement('canvas');canvas.width=image.width*scale;canvas.height=image.height*scale
   const pen=canvas.getContext('2d')!;pen.drawImage(image,0,0,canvas.width,canvas.height)
   const code=read(pen.getImageData(0,0,canvas.width,canvas.height).data,canvas.width,canvas.height),id=code?payIdFrom(code.data):''
   if(id)found(id);else tell('No Aroha payment code was found in that picture.')
  }catch{tell('That picture could not be read.')}
 }
 return <Sheet title="Scan and pay" close={close}><video ref={video} className="camera" muted playsInline/><p role="status">{message}</p>
 <label className="chip file">Choose a picture<input type="file" accept="image/*" onChange={e=>void picture(e.target.files?.[0])}/></label> <button type="button" className="chip" onClick={type}>Type a pay ID</button></Sheet>
}
export function Requests({requests,accounts,ask}:{requests:Data['requests'],accounts:Account[],ask:Ask}){
 if(!requests.length)return null
 return <section><h2>Money requests</h2>{requests.map(r=><div className="row" key={r.id}><div><b>{r.incoming?r.person+' asked for ':'You asked '+r.person+' for '}{cash(r.amount)}</b>{r.note&&<small>{r.note}</small>}</div>
 <div className="actions">{r.incoming?<><button type="button" onClick={()=>ask({action:'Pay request',ref:r.id,source:accounts[0]?.account_number,amount:String(r.amount),person:r.person})}>Pay</button><button type="button" onClick={()=>ask({action:'Decline request',ref:r.id,amount:String(r.amount),person:r.person})}>Decline</button></>:
 <button type="button" onClick={()=>ask({action:'Cancel request',ref:r.id,amount:String(r.amount),person:r.person})}>Cancel</button>}</div></div>)}</section>
}
export function SetUpPayments({ask}:{ask:Ask}){
 const [error,warn]=useState('')
 return <section><h2>Set up your pay ID</h2><small>Choose an ID people can pay you on, and a PIN for quick payments.</small>
 <form onSubmit={e=>{e.preventDefault();const f=Object.fromEntries(new FormData(e.currentTarget)) as Record<string,string>;if(f.pin!==f.again){warn('The two PINs do not match.');return}warn('');ask({action:'Set up payments',target:f.id,pin:f.pin})}}>
 <label>Pay ID<input name="id" required pattern="[a-z0-9][a-z0-9.]{2,29}" title="3 to 30 small letters, numbers or dots" autoCapitalize="none" autoComplete="off" placeholder="ravi.kumar"/></label>
 <div className="pair"><label>6-digit PIN<input name="pin" type="password" required pattern="[0-9]{6}" maxLength={6} inputMode="numeric" autoComplete="new-password"/></label>
 <label>Repeat PIN<input name="again" type="password" required pattern="[0-9]{6}" maxLength={6} inputMode="numeric" autoComplete="new-password"/></label></div>
 {error&&<p role="alert">{error}</p>}<button className="primary">Set up</button></form></section>
}
