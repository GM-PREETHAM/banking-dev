import {ArrowDownLeft,ArrowUpRight,Building2,FileText,HandCoins,Landmark,QrCode,ReceiptText,ScanLine,Send} from 'lucide-react'
import {cash,dayOf,showDay,type Entry} from './types'
export type Panel='Send'|'Scan'|'Receive'|'Request'|'Bank'|'Bills'|'Loans'|'Statement'
const ACTIONS:[Panel,string,typeof Send][]=[['Send','Send money',Send],['Scan','Scan & pay',ScanLine],['Receive','Receive',QrCode],['Request','Request money',HandCoins],
 ['Bank','Bank transfer',Building2],['Bills','Pay bills',ReceiptText],['Loans','Loans',Landmark],['Statement','Statement',FileText]]
export function QuickActions({open,ready}:{open:(p:Panel)=>void,ready:(p:Panel)=>boolean}){
 return <section className="quick" aria-label="Quick actions">{ACTIONS.map(([panel,label,Icon])=><button type="button" key={panel} disabled={!ready(panel)} onClick={()=>open(panel)}><span><Icon size={22}/></span>{label}</button>)}</section>
}
/** Who an entry was with: a person here, an account at another bank, or the bank itself. */
export const party=(e:Entry)=>e.person||e.channel||e.memo
export function Recent({entries,hidden,all}:{entries:Entry[],hidden:boolean,all:()=>void}){
 return <section><div className="line"><h2>Recent activity</h2><button type="button" onClick={all}>See all</button></div>
 {entries.slice(0,6).map(e=><div className="row" key={e.id+e.ledger}><i className={e.delta>0?'credit':''}>{e.delta>0?<ArrowDownLeft size={18}/>:<ArrowUpRight size={18}/>}</i>
 <div><b>{party(e)}</b><small>{[e.note||e.memo,showDay(dayOf(e))].join(' · ')}</small></div><b className={e.delta>0?'credit':''}>{hidden?'••••':(e.delta>0?'+':'−')+cash(Math.abs(e.delta))}</b></div>)}
 {!entries.length&&<p>No activity yet.</p>}</section>
}
