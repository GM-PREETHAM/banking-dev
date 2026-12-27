import {useState} from 'react'
import {downloadReceipt} from './statement'
import {cash,showDay,status,type Order} from './types'
export const receiptLines=(o:Order):[string,string][]=>[
 ['Reference',o.reference||o.id],['Status',status(o)],['Type',o.channel||o.operation],['Date',showDay(o.day)],
 [o.operation==='Deposit'||o.operation==='Loan'||o.operation==='Interest'?'To account':'From account',o.source],
 ...(o.person?[['To',o.person] as [string,string]]:[]),...(o.target?[[['Bank transfer','Bill'].includes(o.operation)?'Paid to':'To account',o.target] as [string,string]]:[]),...(o.note?[['Note',o.note] as [string,string]]:[]),
 ...(o.original?[['Reverses',o.original] as [string,string]]:[]),
 ...(o.reason?[['Reason',o.reason] as [string,string]]:[])]
export default function Receipt({order,fresh,close}:{order:Order,fresh:boolean,close:()=>void}){
 const [error,warn]=useState('')
 return <dialog aria-label="Receipt" className="receipt" ref={el=>{if(el&&!el.open)el.showModal()}} onClose={close}>
 <small>AROHA LEDGER · RECEIPT</small><div className="total">{cash(order.amount)}</div>
 <dl>{receiptLines(order).map(([k,v])=><div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl>
 {fresh&&<p className="done" role="status">{status(order)==='Completed'?'Payment successful':status(order)==='Returned'?'Payment returned to your account':status(order)==='Processing'?'Payment accepted':'Waiting for staff approval'}</p>}{error&&<p role="alert">{error}</p>}
 <button className="primary" type="button" onClick={()=>void downloadReceipt(order,receiptLines(order)).catch(()=>warn('Could not create the PDF. Please try again.'))}>Download receipt</button>
 <button type="button" onClick={close}>Close</button></dialog>
}
