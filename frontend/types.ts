export type Account={account_number:string,kind:string,status:string,display_name:string,balance:number,available?:number}
export type Order={id:string,source:string,operation:string,amount:number,state:string,maturity:string|null,paid:number,target:string|null,ready:boolean,rate:number,interest:number,
 reference?:string,day?:string,term?:number|null,payoff?:number,reason?:string|null,original?:string|null}
export type Entry={id:number,ledger:string,other:string,posted:string,memo:string,delta:number,ref:string,day?:string}
export type Installment={loan:string,no:number,due:string,principal:number,interest:number,fee:number,paid:string|null,overdue:boolean}
export type Schedule={id:string,source:string,target:string,amount:number,every:string,next_date:string,times:number,done:number}
export type Notice={id:number,message:string,day:string,seen:boolean}
export type Reversal={id:string,operation:string,amount:number,source:string,target:string|null,reason:string,requested_by:string,reference:string}
export type Payee={id:string,nickname:string,account_number:string,trusted?:boolean}
export type Row=Record<string,string|number|boolean>
export type Command={action:string,source?:string,target?:string,amount?:string,ref?:string,name?:string,term?:string,start?:string,every?:string}
export type Ask=(command:Command)=>void
export type Data={today:string,verified:boolean,accounts:Account[],orders:Order[],entries:Entry[],payees:Payee[],rates:Record<string,number>,
 installments:Installment[],schedules:Schedule[],notices:Notice[],
 totals:Row[],trial:Row[],users:Row[],audit:Row[],checks:Row[],closes:Row[],reversals:Reversal[]}
/** Every list starts empty, so each role's screens can read the same shape. */
export const empty:Data={today:'',verified:false,accounts:[],orders:[],entries:[],payees:[],rates:{},installments:[],schedules:[],notices:[],totals:[],trial:[],users:[],audit:[],checks:[],closes:[],reversals:[]}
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
 if(o.state==='settled')return 'Closed'
 return ['Loan','FD','RD'].includes(o.operation)?'Active':'Completed'
}
