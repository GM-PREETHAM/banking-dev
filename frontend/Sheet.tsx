import type {ReactNode} from 'react'
import {X} from 'lucide-react'
/** A panel over the page. It slides up from the bottom on phones. */
export default function Sheet({title,close,children}:{title:string,close:()=>void,children:ReactNode}){
 return <dialog className="sheet" aria-label={title} ref={el=>{if(el&&!el.open)el.showModal()}} onClose={close}>
 <div className="line"><h2>{title}</h2><button type="button" aria-label="Close panel" onClick={close}><X size={19}/></button></div>{children}</dialog>
}
