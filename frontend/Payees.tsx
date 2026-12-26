import type {Payee} from './types'
type Props={payees:Payee[],onPay:(account:string)=>void,onSave:(name:string,target:string)=>void,onRemove:(payee:Payee)=>void}
export default function Payees({payees,onPay,onSave,onRemove}:Props){
 return <section><h2>Saved payees</h2>
 {payees.map(p=><div className="row" key={p.id}><div><b>{p.nickname}</b><small>{p.account_number}</small>{p.trusted===false&&<small>New · Up to ₹10,000 a day until the next business day</small>}</div>
 <div className="actions"><button type="button" aria-label={'Pay '+p.nickname} onClick={()=>onPay(p.account_number)}>Pay</button><button type="button" aria-label={'Remove '+p.nickname} onClick={()=>onRemove(p)}>Remove</button></div></div>)}
 {!payees.length&&<small>Save an account you pay often, then choose it when you transfer.</small>}
 <details><summary>Add a payee</summary><form onSubmit={e=>{e.preventDefault();const f=new FormData(e.currentTarget);onSave(String(f.get('name')),String(f.get('payee')));e.currentTarget.reset()}}>
 <label>Name<input name="name" required minLength={2} maxLength={40} placeholder="Ravi"/></label>
 <label>Account number<input name="payee" required pattern="[0-9]{12}" inputMode="numeric" placeholder="12 digits"/></label>
 <button className="primary">Save payee</button></form></details></section>
}
