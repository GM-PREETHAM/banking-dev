import {useState} from 'react'
import Sheet from './Sheet'
import {cash,type Account,type Ask,type Data} from './types'
export function AccountPicker({accounts,label}:{accounts:Account[],label:string}){
 return <label>{label}<select required name="source">{accounts.map(a=><option key={a.account_number} value={a.account_number}>{a.kind} · {a.account_number.slice(-4)} · {cash(a.available??a.balance)}</option>)}</select></label>
}
const MODES:Record<string,string>={
 IMPS:'Arrives in seconds. Up to ₹5,00,000.',
 NEFT:'Sent when the bank closes its day. Up to ₹10,00,000.',
 RTGS:'For large payments, ₹2,00,000 to ₹25,00,000.'}
type Props={data:Data,accounts:Account[],ask:Ask,close:()=>void}
/** Payments to saved accounts at other banks. */
export function BankTransfer({data,accounts,ask,close}:Props){
 const [mode,choose]=useState('IMPS'),[adding,add]=useState(false)
 return <Sheet title="Bank transfer" close={close}>{adding||!data.beneficiaries.length?
 <form onSubmit={e=>{e.preventDefault();const f=Object.fromEntries(new FormData(e.currentTarget)) as Record<string,string>;add(false);ask({action:'Save beneficiary',name:f.name,target:f.number,ifsc:f.ifsc.toUpperCase()})}}>
 <small>Save the account first, then send money to it.</small>
 <label>Account holder<input name="name" required minLength={2} maxLength={40} placeholder="Asha Menon"/></label>
 <label>Account number<input name="number" required pattern="[0-9]{9,18}" title="9 to 18 digits" inputMode="numeric" autoComplete="off"/></label>
 <label>IFSC<input name="ifsc" required pattern="[A-Za-z]{4}0[A-Za-z0-9]{6}" title="11 characters, such as ABCD0123456" maxLength={11} autoCapitalize="characters" autoComplete="off" placeholder="ABCD0123456"/></label>
 <button className="primary">Save account</button>{!!data.beneficiaries.length&&<button type="button" onClick={()=>add(false)}>Back</button>}</form>:
 <form onSubmit={e=>{e.preventDefault();const f=Object.fromEntries(new FormData(e.currentTarget)) as Record<string,string>,to=data.beneficiaries.find(b=>b.id===f.to)!;ask({action:'Bank transfer',ref:to.id,person:to.name+' · '+to.number,source:f.source,amount:f.amount,note:f.note,mode})}}>
 <label>Pay to<select name="to">{data.beneficiaries.map(b=><option key={b.id} value={b.id}>{b.name} · {b.ifsc} · {b.number}</option>)}</select></label>
 <button type="button" className="chip" onClick={()=>add(true)}>Add an account</button>
 <div className="modes" role="group" aria-label="Transfer type">{Object.keys(MODES).map(m=><button type="button" key={m} aria-pressed={mode===m} onClick={()=>choose(m)}>{m}</button>)}</div><small>{MODES[mode]}</small>
 <label>Amount<div className="big"><span>₹</span><input name="amount" required inputMode="decimal" pattern="[0-9]{1,8}([.][0-9]{1,2})?" title="An amount in rupees" placeholder="0"/></div></label>
 <label>Note (optional)<input name="note" maxLength={80}/></label><AccountPicker accounts={accounts} label="Pay from"/>
 <small>Staff check payments of ₹50,000 or more, and first payments above ₹10,000 to a new account.</small>
 <button className="primary">Review payment</button></form>}</Sheet>
}
export function PayBill({data,accounts,ask,close}:Props){
 const kinds=Object.keys(data.billers),[kind,choose]=useState('Mobile recharge')
 return <Sheet title="Pay bills" close={close}><div className="modes" role="group" aria-label="Bill type">{kinds.map(k=><button type="button" key={k} aria-pressed={kind===k} onClick={()=>choose(k)}>{k}</button>)}</div>
 <form key={kind} onSubmit={e=>{e.preventDefault();const f=Object.fromEntries(new FormData(e.currentTarget)) as Record<string,string>;ask({action:'Bill',mode:kind,name:f.biller,person:f.biller+' · '+f.number,target:f.number,source:f.source,amount:f.amount})}}>
 <label>Company<select name="biller">{(data.billers[kind]||[]).map(b=><option key={b}>{b}</option>)}</select></label>
 <label>{kind==='Mobile recharge'?'Mobile number':'Customer number'}<input name="number" required pattern="[A-Za-z0-9\-]{6,20}" title="6 to 20 letters or numbers" autoComplete="off"/></label>
 <label>Amount<div className="big"><span>₹</span><input name="amount" required inputMode="decimal" pattern="[0-9]{1,5}([.][0-9]{1,2})?" title="An amount up to 50,000" placeholder="0"/></div></label>
 <AccountPicker accounts={accounts} label="Pay from"/><button className="primary">Review payment</button></form></Sheet>
}
