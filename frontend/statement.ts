import {NOTICE,site} from './Notice'
import {asDate,dayOf,showDay,type Account,type Entry,type Order} from './types'
const paise=(n:number)=>Math.round(n*100)
const money=(p:number)=>(p/100).toLocaleString('en-IN',{minimumFractionDigits:2,maximumFractionDigits:2})
/** Builds a PDF statement in the browser, with a running balance for each account. Dates are optional. */
export async function downloadStatement(login:string,accounts:Account[],entries:Entry[],from='',to=''){
 const {jsPDF}=await import('jspdf')
 const pdf=new jsPDF({unit:'mm',format:'a4'})
 const left=15,right=195,bottom=278
 let y=20
 const text=(value:string,x:number,align:'left'|'right'='left')=>pdf.text(value,x,y,{align})
 function heading(){
  pdf.setFont('helvetica','bold');pdf.setFontSize(9)
  text('Date',left);text('Description',42);text('To or from',85);text('Amount (INR)',158,'right');text('Balance (INR)',right,'right')
  pdf.setDrawColor(160);pdf.line(left,y+2,right,y+2)
  pdf.setFont('helvetica','normal');y+=7
 }
 pdf.setFont('helvetica','bold');pdf.setFontSize(18);text('Aroha Ledger',left)
 pdf.setFont('helvetica','normal');pdf.setFontSize(10)
 y+=7;text('Account statement for '+login,left);text('Created '+new Date().toLocaleDateString('en-IN',{dateStyle:'medium'}),right,'right')
 if(from||to){y+=5;text((from?'From '+showDay(from):'Up to')+(to?(from?' to ':' ')+showDay(to):''),left)}
 if(site.online){y+=5;pdf.setTextColor(110);text(NOTICE,left);pdf.setTextColor(0)}
 for(const account of accounts){
  const history=entries.filter(e=>e.ledger===account.account_number).sort((a,b)=>a.id-b.id)
  const rows=history.filter(e=>(!from||dayOf(e)>=from)&&(!to||dayOf(e)<=to))
  y+=14;if(y>bottom-20){pdf.addPage();y=20}
  pdf.setFont('helvetica','bold');pdf.setFontSize(12);text(account.kind+' account '+account.account_number,left);y+=8
  heading()
  let balance=from?history.filter(e=>dayOf(e)<from).reduce((sum,e)=>sum+paise(e.delta),0):0
  if(from){text('Opening balance',left);text(money(balance),right,'right');y+=6}
  for(const e of rows){
   if(y>bottom){pdf.addPage();y=20;heading()}
   balance+=paise(e.delta)
   text(asDate(dayOf(e)).toLocaleDateString('en-IN'),left);text(e.memo.slice(0,24),42);text((e.person||e.other).slice(0,26),85);text(money(paise(e.delta)),158,'right');text(money(balance),right,'right')
   y+=6
  }
  if(!rows.length){text('No transactions yet.',left);y+=6}
  pdf.setFont('helvetica','bold');text('Closing balance',left);text(money(balance),right,'right');pdf.setFont('helvetica','normal')
 }
 const pages=pdf.getNumberOfPages()
 for(let i=1;i<=pages;i++){pdf.setPage(i);pdf.setFontSize(8);pdf.text(`Page ${i} of ${pages}`,right,290,{align:'right'})}
 pdf.save('Aroha statement '+new Date().toISOString().slice(0,10)+'.pdf')
}
export async function downloadReceipt(order:Order,lines:[string,string][]){
 const {jsPDF}=await import('jspdf')
 const pdf=new jsPDF({unit:'mm',format:'a5'})
 pdf.setFont('helvetica','bold');pdf.setFontSize(18);pdf.text('Aroha Ledger',15,20)
 pdf.setFontSize(22);pdf.text('INR '+money(paise(order.amount)),15,36)
 pdf.setFontSize(10)
 let y=50
 for(const [label,value] of lines){
  const parts=pdf.splitTextToSize(value,75) as string[]
  pdf.setFont('helvetica','normal');pdf.text(label,15,y);pdf.setFont('helvetica','bold');pdf.text(parts,133,y,{align:'right'})
  y+=5*parts.length+4
 }
 if(site.online){pdf.setFont('helvetica','normal');pdf.setTextColor(110);pdf.text(NOTICE,15,y+6)}
 pdf.save('Aroha receipt '+(order.reference||order.id)+'.pdf')
}
