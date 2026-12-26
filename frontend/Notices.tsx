import {showDay,type Notice} from './types'
export default function Notices({notices}:{notices:Notice[]}){
 return <section aria-label="Notifications" className="notices"><h2>Notifications</h2>
 {notices.map(n=><div className="row" key={n.id}><div>{!n.seen&&<span className="state pending">New</span>} {n.message}<small>{showDay(n.day)}</small></div></div>)}
 {!notices.length&&<small>Payments, approvals and new sign-ins will appear here.</small>}</section>
}
