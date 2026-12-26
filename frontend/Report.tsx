import type {ReactNode} from 'react'
import type {Row} from './types'
const cell=(v:unknown)=>typeof v==='boolean'?(v?'Yes':'NO'):String(v??'')
/** A table with a CSV download. Values that a spreadsheet could run as a formula are quoted. */
export default function Report({title,rows,children}:{title:string,rows:Row[],children?:ReactNode}){
 const fields=Object.keys(rows[0]||{})
 const csv=()=>[fields,...rows.map(r=>fields.map(k=>cell(r[k]).replace(/^[=+@-](?=\D)/,"'$&")))].map(r=>r.map(v=>'"'+v.replaceAll('"','""')+'"').join(',')).join('\r\n')
 return <section><div className="line"><h2>{title}</h2>{!!rows.length&&<a className="chip" download={title+'.csv'} href={'data:text/csv;charset=utf-8,'+encodeURIComponent(csv())}>Export CSV</a>}</div>{children}
 <div className="scroll"><table><thead><tr>{fields.map(f=><th key={f}>{f.replaceAll('_',' ')}</th>)}</tr></thead><tbody>{rows.map((r,i)=><tr key={i}>{fields.map(f=><td key={f}>{cell(r[f])}</td>)}</tr>)}</tbody></table></div>{!rows.length&&<small>No records yet.</small>}</section>
}
