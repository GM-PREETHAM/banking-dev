import {useState} from 'react'
import {downloadReceipt} from './statement'
import {cash,showDay,status,type Order} from './types'
export const receiptLines=(o:Order):[string,string][]=>[
 ['Reference',o.reference||o.id],['Status',status(o)],['Type',o.operation],['Date',showDay(o.day)],
 [o.operation==='Deposit'||o.operation==='Loan'||o.operation==='Interest'?'To account':'From account',o.source],
 ...(o.target?[['To account',o.target] as [string,string]]:[]),
 ...(o.original?[['Reverses',o.original] as [string,string]]:[]),
 ...(o.reason?[['Reason',o.reason] as [string,string]]:[])]
export default function Receipt({order,close}:{order:Order,close:()=>void}){
 const [error,warn]=useState('')
 return <dialog aria-label="Receipt" className="receipt" ref={el=>{if(el&&!el.open)el.showModal()}} onClose={close}>
 <small>AROHA LEDGER · RECEIPT</small><div className="total">{cash(order.amount)}</div>
 <dl>{receiptLines(order).map(([k,v])=><div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl>
 <small>Demo only. Simulated money.</small>{error&&<p role="alert">{error}</p>}
 <button className="primary" type="button" onClick={()=>void downloadReceipt(order,receiptLines(order)).catch(()=>warn('Could not create the PDF. Please try again.'))}>Download receipt</button>
 <button type="button" onClick={close}>Close</button></dialog>
}
