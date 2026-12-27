/** The public website says what it is. A copy on your own computer does not show or print this. */
export const site={online:false}
export const NOTICE='Aroha Ledger is a software project, not a licensed bank. Not real money.'
export default function Notice(){
 return site.online?<small className="notice" role="note">{NOTICE} Never enter real bank, card or ID details.</small>:null
}
