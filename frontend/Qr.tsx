import qrcode from 'qrcode-generator'

/** Draws the authenticator setup key as a QR code in the browser. The key is not sent anywhere. */
export default function Qr({login,secret}:{login:string,secret:string}){
 const code=qrcode(0,'M')
 code.addData('otpauth://totp/'+encodeURIComponent('Aroha Ledger:'+login)+'?secret='+secret+'&issuer='+encodeURIComponent('Aroha Ledger')+'&algorithm=SHA1&digits=6&period=30')
 code.make()
 const size=code.getModuleCount(),quiet=4
 let path=''
 for(let y=0;y<size;y++)for(let x=0;x<size;x++)if(code.isDark(y,x))path+=`M${x+quiet} ${y+quiet}h1v1h-1z`
 return <svg className="qr" role="img" aria-label="Authenticator setup QR code" viewBox={`0 0 ${size+2*quiet} ${size+2*quiet}`} shapeRendering="crispEdges">
 <rect width="100%" height="100%" fill="#fff"/><path d={path} fill="#000"/></svg>
}
