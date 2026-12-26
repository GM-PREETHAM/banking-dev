import Suite from './Suite'
import {Access} from './Access'
import {useState,useEffect} from 'react'
import {createRoot} from 'react-dom/client'
import {Aperture, Landmark, ArrowDownUp, Eye, EyeOff, ArrowDownLeft, ArrowUpRight, Search, Users, CircleCheck, Clock, Wallet, ChevronRight} from 'lucide-react'
import '@fontsource-variable/manrope'
import './style.css'
import snapshot from './rates.json'
import regions from './regions.json'

const rates:Record<string,number>=snapshot.inr
const names=new Intl.DisplayNames('en',{type:'currency'})
const countries=new Intl.DisplayNames('en',{type:'region'})
const currencies=Intl.supportedValuesOf('currency').filter(c=>rates[c.toLowerCase()]>0)
const options=Object.entries(regions).filter(([r,c])=>r.length===2 && currencies.includes(c)).map(([r,c])=>[countries.of(r)!,c]).sort(([a],[b])=>a.localeCompare(b))
const money=(n:number,currency='INR')=>new Intl.NumberFormat('en-IN',{style:'currency',currency}).format(n)
function Converter(){
 const [amount,setAmount]=useState('10000')
 const [from,setFrom]=useState('INR'),[to,setTo]=useState('USD')
 const rate=rates[to.toLowerCase()]/rates[from.toLowerCase()]
 const valid=/^\d{1,12}(\.\d{0,4})?$/.test(amount)
 function picker(value:string,change:(v:string)=>void,label:string){
 return <select aria-label={label} value={value} onChange={e=>change(e.target.value)}>
 <optgroup label="Currencies">{currencies.map(c=><option key={c} value={c}>{c} · {names.of(c)}</option>)}</optgroup>
 <optgroup label="Countries and regions">{options.map(([r,c])=><option key={r} value={c}>{r} · {c}</option>)}</optgroup></select>}
 return <section><h2><ArrowDownUp size={20}/> Currency converter</h2>
 <label htmlFor="amount">Amount</label><div className="field"><input id="amount" inputMode="decimal" value={amount} onChange={e=>setAmount(e.target.value)}/>{picker(from,setFrom,'From currency')}</div>
 <div className="swap"><span>Estimated value</span><button aria-label="Swap currencies" onClick={()=>{setFrom(to);setTo(from)}}><ArrowDownUp size={17}/></button></div>
 <div className="field"><output aria-live="polite">{valid?money(Number(amount)*rate,to):'—'}</output>{picker(to,setTo,'To currency')}</div>
 <p>{valid?'1 '+from+' = '+Number(rate.toPrecision(6))+' '+to:'Enter up to 12 digits and 4 decimal places.'}</p>
 <small>Indicative rates · {snapshot.date}<br/>Offline snapshot · No exchange or fees applied</small></section>
}
createRoot(document.getElementById('root')!).render(<Access>{(name,role,demo)=><Suite name={name} role={role} demo={demo}><Converter/></Suite>}</Access>)
