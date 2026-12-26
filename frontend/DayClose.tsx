import Report from './Report'
import {cash,showDay,type Ask,type Reversal,type Row} from './types'
export function DayClose({today,checks,closes,ask}:{today:string,checks:Row[],closes:Row[],ask:Ask}){
 const agree=checks.every(c=>c.ok)
 return <><section><h2>End of day</h2><div className="total">{showDay(today)}</div>
 <p>{agree?'The books balance.':'The books do not balance. Check the table below.'}</p>
 <small>Closing a day adds savings interest, opens the next day, then pays matured deposits and collects EMIs, recurring deposits and scheduled payments. It cannot be undone. Close 30 days to see a month of banking.</small>
 <div className="actions"><button type="button" onClick={()=>ask({action:'End of day',term:'1'})}>Close 1 day</button><button type="button" onClick={()=>ask({action:'End of day',term:'30'})}>Close 30 days</button></div></section>
 <Report title="Ledger checks" rows={checks}/><Report title="Closed days" rows={closes}/></>
}
export function Reversals({reversals,ask}:{reversals:Reversal[],ask:Ask}){
 return <section><h2>Reversals to review</h2><small>Staff ask for a reversal. You decide. Approving posts the opposite entry and keeps the original.</small>
 {reversals.map(r=><div className="row" key={r.id}><div><b>{r.operation} · {cash(r.amount)}</b><small>{r.reference} · {r.source} {r.target&&'→ '+r.target}</small><small>{r.reason} · Asked by {r.requested_by}</small></div>
 <div className="actions">{['Approve reversal','Decline reversal'].map(action=><button type="button" key={action} onClick={()=>ask({action,ref:r.id,amount:String(r.amount)})}>{action}</button>)}</div></div>)}
 {!reversals.length&&<p>Nothing to review.</p>}</section>
}
