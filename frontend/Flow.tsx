import {useState} from 'react'
import {asDate,dayOf,type Entry} from './types'
const MONTHS=6
const exact=new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR'})
const short=new Intl.NumberFormat('en-IN',{notation:'compact',maximumFractionDigits:1})
/** Rounds up to a tidy axis maximum. */
function ceiling(n:number){
 const unit=10**Math.floor(Math.log10(n))
 return [1,2,3,4,6,8,10].map(m=>m*unit).find(v=>v>=n)!
}
/** Money in and out by month. Moves between the customer's own accounts are left out. */
export default function Flow({entries,own,today}:{entries:Entry[],own:string[],today:string}){
 const [active,point]=useState(-1)
 const now=today?asDate(today):new Date()
 const months=Array.from({length:MONTHS},(_,i)=>{
  const d=new Date(now.getFullYear(),now.getMonth()-MONTHS+1+i,1)
  return {year:d.getFullYear(),month:d.getMonth(),label:d.toLocaleString('en-IN',{month:'short'}),long:d.toLocaleString('en-IN',{month:'long',year:'numeric'}),in:0,out:0}
 })
 for(const e of entries){
  if(own.includes(e.other))continue
  const d=asDate(dayOf(e)),m=months.find(x=>x.year===d.getFullYear()&&x.month===d.getMonth())
  if(m){if(e.delta>0)m.in+=e.delta;else m.out-=e.delta}
 }
 const peak=Math.max(...months.flatMap(m=>[m.in,m.out]))
 if(!peak)return <section><h2>Money in and out</h2><p>No activity in the last six months.</p></section>
 const top=ceiling(peak)
 return <section className="flow"><div className="line"><h2>Money in and out</h2><div className="legend"><span><i className="in"/>In</span><span><i className="out"/>Out</span></div></div>
 <small>Last six months · Moves between your own accounts are left out</small>
 <div className="plot" onPointerLeave={()=>point(-1)}>
 {[1,.5,0].map(f=><div key={f} className="gridline" style={{bottom:f*100+'%'}}><span>{short.format(top*f)}</span></div>)}
 <div className="columns">{months.map((m,i)=><div key={m.long} className="month" tabIndex={0} role="img" aria-label={`${m.long}: ${exact.format(m.in)} in, ${exact.format(m.out)} out`}
 onPointerEnter={()=>point(i)} onFocus={()=>point(i)} onBlur={()=>point(-1)}>
 <div className="bar in" style={{height:m.in/top*100+'%'}}/><div className="bar out" style={{height:m.out/top*100+'%'}}/>
 {active===i&&<div className={'tip'+(i>=MONTHS/2?' left':'')}><b>{m.long}</b><span><i className="in"/>In {exact.format(m.in)}</span><span><i className="out"/>Out {exact.format(m.out)}</span></div>}
 </div>)}</div></div>
 <div className="months" aria-hidden="true">{months.map(m=><span key={m.long}>{m.label}</span>)}</div>
 <details><summary>View as table</summary><div className="scroll"><table><thead><tr><th>Month</th><th>In</th><th>Out</th></tr></thead><tbody>{months.map(m=><tr key={m.long}><td>{m.long}</td><td>{exact.format(m.in)}</td><td>{exact.format(m.out)}</td></tr>)}</tbody></table></div></details>
 </section>
}
