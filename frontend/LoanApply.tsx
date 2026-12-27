import {useState} from 'react'
import {AccountPicker} from './Money'
import {cash,type Account,type Ask,type Data} from './types'
/** An estimate for the form. The server calculates the real repayment plan. */
function emi(amount:number,rate:number,months:number){
 const r=rate/1200,growth=(1+r)**months
 return amount>=1000&&r>0&&months>0?amount*r*growth/(growth-1):0
}
const years=(m:number)=>m<12?m+' months':m%12?Math.floor(m/12)+' years '+m%12+' months':m/12+(m===12?' year':' years')
const TERMS=[3,6,12,24,36,48,60,84,120,180,240]
export default function LoanApply({loans,accounts,ask}:{loans:Data['loans'],accounts:Account[],ask:Ask}){
 const [kind,choose]=useState('Personal'),[amount,set]=useState('100000'),[months,last]=useState(12)
 const product=loans[kind],monthly=product?emi(Number(amount),product.rate,months):0
 if(!product)return null
 return <section><h2>Apply for a loan</h2>
 <div className="modes" role="group" aria-label="Loan type">{Object.keys(loans).map(k=><button type="button" key={k} aria-pressed={kind===k} onClick={()=>{choose(k);last(m=>Math.min(m,loans[k].months))}}>{k}</button>)}</div>
 <form onSubmit={e=>{e.preventDefault();const f=Object.fromEntries(new FormData(e.currentTarget)) as Record<string,string>
  ask({action:'Loan',person:kind+' loan',source:f.source,amount,term:String(months),loan:{kind,purpose:f.purpose,employment:f.employment,income:f.income,obligations:f.obligations}})}}>
 <div className="pair"><label>Loan amount<input value={amount} onChange={e=>set(e.target.value)} required inputMode="decimal" pattern="[0-9]{4,8}([.][0-9]{1,2})?" title={'₹1,000 to '+cash(product.most)}/></label>
 <label>Repay over<select value={months} onChange={e=>last(Number(e.target.value))}>{TERMS.filter(t=>t<=product.months).map(t=><option key={t} value={t}>{years(t)}</option>)}</select></label></div>
 <div className="quote"><div><small>Monthly EMI</small><b>{monthly?cash(monthly):'—'}</b></div><div><small>Interest rate</small><b>{product.rate}% a year</b></div><div><small>Total interest</small><b>{monthly?cash(monthly*months-Number(amount)):'—'}</b></div></div>
 <label>What is it for?<input name="purpose" required minLength={3} maxLength={100} placeholder="Home repairs"/></label>
 <div className="pair"><label>Type of work<select name="employment">{['Salaried','Self-employed','Business owner','Student','Retired'].map(w=><option key={w}>{w}</option>)}</select></label>
 <label>Monthly income<input name="income" required inputMode="decimal" pattern="[0-9]{1,8}([.][0-9]{1,2})?" placeholder="60000"/></label></div>
 <div className="pair"><label>EMIs you already pay<input name="obligations" inputMode="decimal" pattern="[0-9]{1,8}([.][0-9]{1,2})?" placeholder="0"/></label><AccountPicker accounts={accounts} label="Pay into"/></div>
 <small>Up to {cash(product.most)}. All your EMIs together can be up to half of your income. Staff review each application. A missed EMI adds a ₹100 late fee.</small>
 <button className="primary" disabled={!accounts.length}>{accounts.length?'Review application':'Active account required'}</button></form></section>
}
