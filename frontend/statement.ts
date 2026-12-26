import type {Account,Entry} from './Suite'
const paise=(n:number)=>Math.round(n*100)
const money=(p:number)=>(p/100).toLocaleString('en-IN',{minimumFractionDigits:2,maximumFractionDigits:2})
/** Builds a PDF statement in the browser, with a running balance for each account. */
export async function downloadStatement(login:string,accounts:Account[],entries:Entry[]){
 const {jsPDF}=await import('jspdf')
 const pdf=new jsPDF({unit:'mm',format:'a4'})
 const left=15,right=195,bottom=278
 let y=20
 const text=(value:string,x:number,align:'left'|'right'='left')=>pdf.text(value,x,y,{align})
 function heading(){
  pdf.setFont('helvetica','bold');pdf.setFontSize(9)
  text('Date',left);text('Description',42);text('Other account',85);text('Amount (INR)',158,'right');text('Balance (INR)',right,'right')
  pdf.setDrawColor(160);pdf.line(left,y+2,right,y+2)
  pdf.setFont('helvetica','normal');y+=7
 }
 pdf.setFont('helvetica','bold');pdf.setFontSize(18);text('Aroha Bank',left)
 pdf.setFont('helvetica','normal');pdf.setFontSize(10)
 y+=7;text('Account statement for '+login,left);text('Created '+new Date().toLocaleDateString('en-IN',{dateStyle:'medium'}),right,'right')
 y+=5;pdf.setTextColor(110);text('Demo only. Simulated money, not a real bank document.',left);pdf.setTextColor(0)
 for(const account of accounts){
  const rows=entries.filter(e=>e.ledger===account.account_number).sort((a,b)=>a.id-b.id)
  y+=14;if(y>bottom-20){pdf.addPage();y=20}
  pdf.setFont('helvetica','bold');pdf.setFontSize(12);text(account.kind+' account '+account.account_number,left);y+=8
  heading()
  let balance=0
  for(const e of rows){
   if(y>bottom){pdf.addPage();y=20;heading()}
   balance+=paise(e.delta)
   text(new Date(e.posted).toLocaleDateString('en-IN'),left);text(e.memo,42);text(e.other,85);text(money(paise(e.delta)),158,'right');text(money(balance),right,'right')
   y+=6
  }
  if(!rows.length){text('No transactions yet.',left);y+=6}
  pdf.setFont('helvetica','bold');text('Closing balance',left);text(money(balance),right,'right');pdf.setFont('helvetica','normal')
 }
 const pages=pdf.getNumberOfPages()
 for(let i=1;i<=pages;i++){pdf.setPage(i);pdf.setFontSize(8);pdf.text(`Page ${i} of ${pages}`,right,290,{align:'right'})}
 pdf.save('Aroha statement '+new Date().toISOString().slice(0,10)+'.pdf')
}
