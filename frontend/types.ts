export type Account={account_number:string,kind:string,status:string,display_name:string,balance:number,available?:number}
export type Order={id:string,source:string,operation:string,amount:number,state:string,maturity:string|null,paid:number,target:string|null,ready:boolean,rate:number,interest:number,
 reference?:string,day?:string,term?:number|null,payoff?:number,reason?:string|null,original?:string|null,
 channel?:string|null,note?:string|null,person?:string|null,customer?:string,loan_kind?:string|null,purpose?:string,employment?:string,income?:number,obligations?:number,planned_emi?:number,share?:number}
export type Entry={id:number,ledger:string,other:string,posted:string,memo:string,delta:number,ref:string,day?:string,channel?:string|null,note?:string|null,person?:string|null}
export type Installment={loan:string,no:number,due:string,principal:number,interest:number,fee:number,paid:string|null,overdue:boolean}
export type Schedule={id:string,source:string,target:string,amount:number,every:string,next_date:string,times:number,done:number}
export type Notice={id:number,message:string,day:string,seen:boolean}
export type Reversal={id:string,operation:string,amount:number,source:string,target:string|null,reason:string,requested_by:string,reference:string}
export type Payee={id:string,nickname:string,account_number:string,trusted?:boolean}
export type Row=Record<string,string|number|boolean>
export type Command={action:string,source?:string,target?:string,amount?:string,ref?:string,name?:string,term?:string,start?:string,every?:string,
 pin?:string,note?:string,mode?:string,ifsc?:string,loan?:Record<string,string>,/** Shown when confirming. Not sent. */person?:string}
export type MoneyRequest={id:string,amount:number,note:string|null,day:string,incoming:boolean,person:string,pay_id:string}
export type Beneficiary={id:string,name:string,ifsc:string,number:string,trusted:boolean}
export type Ask=(command:Command)=>void
export type Data={today:string,verified:boolean,accounts:Account[],orders:Order[],entries:Entry[],payees:Payee[],rates:Record<string,number>,
 installments:Installment[],schedules:Schedule[],notices:Notice[],
 requests:MoneyRequest[],beneficiaries:Beneficiary[],billers:Record<string,string[]>,loans:Record<string,{rate:number,months:number,most:number}>,payId:string,pinSet:boolean,approve:'none'|'pin'|'code',
 totals:Row[],trial:Row[],users:Row[],audit:Row[],checks:Row[],closes:Row[],reversals:Reversal[]}
/** Every list starts empty, so each role's screens can read the same shape. */
export const empty:Data={today:'',verified:false,accounts:[],orders:[],entries:[],payees:[],rates:{},installments:[],schedules:[],notices:[],requests:[],beneficiaries:[],billers:{},loans:{},payId:'',pinSet:false,approve:'code',totals:[],trial:[],users:[],audit:[],checks:[],closes:[],reversals:[]}
const inr=new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR'})
export const cash=(n:number)=>inr.format(n)
/** Business dates arrive as YYYY-MM-DD and have no time zone. */
export const asDate=(day:string)=>new Date(day.slice(0,10)+'T00:00')
export const showDay=(day?:string|null)=>day?asDate(day).toLocaleDateString('en-IN',{dateStyle:'medium'}):''
export const dayOf=(e:Entry)=>e.day||new Date(e.posted).toLocaleDateString('en-CA')
export function status(o:Order){
 if(o.state==='pending')return 'Pending'
 if(o.state==='declined')return 'Declined'
 if(o.state==='reversed')return 'Reversed'
 if(o.state==='returned')return 'Returned'
 if(o.channel==='NEFT'&&o.state==='approved'&&!o.paid)return 'Processing'
 if(o.state==='settled')return 'Closed'
 return ['Loan','FD','RD'].includes(o.operation)?'Active':'Completed'
}
