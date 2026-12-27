import {useState} from 'react'
import {cash,showDay,status,type Ask,type Installment,type Order} from './types'
const SHOWN=8
type Props={orders:Order[],staff:boolean,installments:Installment[],ask:Ask,onReceipt:(o:Order)=>void}
export default function Orders({orders,staff,installments,ask,onReceipt}:Props){
 const [all,show]=useState(false)
 return <section><h2>{staff?'Requests and payments':'Requests and products'}</h2>
 {(all?orders:orders.slice(0,SHOWN)).map(o=><Item key={o.id} order={o} staff={staff} plan={installments.filter(i=>i.loan===o.id)} ask={ask} onReceipt={onReceipt}/>)}
 {orders.length>SHOWN&&<button type="button" onClick={()=>show(!all)}>{all?'Show fewer':'Show all '+orders.length}</button>}
 {!orders.length&&<p>No requests yet.</p>}</section>
}
function Item({order:o,staff,plan,ask,onReceipt}:{order:Order,staff:boolean,plan:Installment[],ask:Ask,onReceipt:(o:Order)=>void}){
 const next=plan.find(i=>!i.paid),emi=next&&next.principal+next.interest+next.fee
 const act=(action:string,amount:number)=><button type="button" key={action} onClick={()=>ask({action,ref:o.id,source:o.source,amount:amount.toFixed(2)})}>{action}</button>
 const active=o.state==='approved'&&!!o.maturity
 return <div className="row order"><div><b>{o.channel&&o.operation!=='Transfer'?o.channel:o.operation} · {cash(o.amount)}</b>
 {staff&&<small>{o.customer}</small>}
 <small>{o.source} {o.target&&'→ '+(o.person?o.person+' · ':'')+o.target}{o.note&&' · '+o.note}</small>
 <small><span className={'state '+status(o).toLowerCase()}>{status(o)}</span> {o.reference} · {showDay(o.day)}</small>
 {staff&&o.loan_kind&&<small className="application">{o.purpose} · {o.employment} · Income {cash(o.income!)} a month · Other EMIs {cash(o.obligations!)} · New EMI {cash(o.planned_emi!)} · Uses {o.share}% of income</small>}
 {o.reason&&<small>Reverses {o.original} · {o.reason}</small>}
 {active&&!o.term&&<small>Due {showDay(o.maturity)}{o.operation==='RD'&&' · '+o.paid+'/3 paid'}</small>}
 {o.rate>0&&['pending','approved'].includes(o.state)&&<small>{o.rate}% a year{o.term?' · '+o.term+' months':active&&' · Interest '+cash(o.interest)+(o.operation==='Loan'?' so far':' at maturity')}</small>}
 {next&&active&&<small className={next.overdue?'late':''}>EMI {next.no} of {plan.length} · {cash(emi!)} {next.overdue?'was due':'due'} {showDay(next.due)}{next.fee>0&&' · Includes late fee'}</small>}</div>
 <div className="actions">
 {staff&&o.state==='pending'&&o.operation!=='Reversal'&&['Approve','Decline'].map(x=>act(x,o.amount))}
 {staff&&o.state==='approved'&&['Deposit','Withdrawal','Transfer'].includes(o.operation)&&act('Reverse',o.amount)}
 {!staff&&active&&o.operation==='Loan'&&next&&act('Pay EMI',emi!)}
 {!staff&&active&&o.operation==='Loan'&&act('Repay',o.payoff??o.amount+(o.interest||0))}
 {!staff&&active&&o.operation==='RD'&&o.paid<3&&act('Installment',o.amount)}
 {!staff&&active&&o.ready&&(o.operation==='FD'||o.operation==='RD'&&o.paid===3)&&act('Collect',(o.operation==='RD'?3:1)*o.amount+(o.interest||0))}
 <button type="button" aria-label={'Receipt '+(o.reference||o.id)} onClick={()=>onReceipt(o)}>Receipt</button></div>
 {!!plan.length&&<details><summary>Repayment plan</summary><div className="scroll"><table><thead><tr><th>EMI</th><th>Due</th><th>Principal</th><th>Interest</th><th>Late fee</th><th>Status</th></tr></thead>
 <tbody>{plan.map(i=><tr key={i.no}><td>{i.no}</td><td>{showDay(i.due)}</td><td>{cash(i.principal)}</td><td>{cash(i.interest)}</td><td>{cash(i.fee)}</td><td>{i.paid?'Paid '+showDay(i.paid):i.overdue?'Overdue':'Upcoming'}</td></tr>)}</tbody></table></div></details>}</div>
}
