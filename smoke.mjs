import assert from 'node:assert/strict'
import {createHmac,randomUUID} from 'node:crypto'
const base=process.env.AROHA_URL||'http://127.0.0.1:18080'
let cookie=''
async function call(path,body,csrf=true){
 const headers={cookie}
 if(body&&csrf)headers['X-CSRF-TOKEN']=(await (await call('token')).json()).token
 headers.cookie=cookie
 const r=await fetch(base+'/api/'+path,{headers:{...headers,'Content-Type':'application/json'},method:body?'POST':'GET',body:JSON.stringify(body)})
 for(const c of r.headers.getSetCookie())cookie=c.split(';')[0]
 return r
}
const post=async(p,b)=>(await call(p,b)).json()
const input={login:'test-'+randomUUID().slice(0,12),password:randomUUID(),role:'ADMIN'}
assert.equal((await fetch(base)).status,200)
assert.equal((await call('me')).status,401)
assert.ok([401,403].includes((await call('register',input,false)).status))
const {setup}=await post('register',input)
assert.ok(setup)
const bits=[...setup].map(s=>'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(s).toString(2).padStart(5,'0')).join('')
const secret=Buffer.from(bits.match(/.{8}/g).map(s=>parseInt(s,2)))
function code(){
 const b=Buffer.alloc(8);b.writeBigInt64BE(BigInt(Math.floor(Date.now()/30000)))
 const d=createHmac('sha1',secret).update(b).digest()
 return String((d.readUInt32BE(d[19]&15)&2147483647)%1000000).padStart(6,'0')
}
const first=code()
assert.ok((await post('verify',{code:first})).ok)
assert.equal((await (await call('me')).json()).login,input.login)
assert.equal((await call('admin')).status,403)
await call('exit',{})
assert.equal((await call('me')).status,401)
assert.ok((await post('login',{...input,password:randomUUID()})).error)
assert.ok((await post('login',input)).next)
assert.ok((await post('verify',{code:'invalid'})).error)
assert.ok((await post('login',input)).next)
assert.ok((await post('verify',{code:first})).error)
assert.equal((await call('me')).status,401)
console.log('Registration, CSRF, role denial, logout, password and OTP rejection passed')
while(code()===first)await new Promise(resolve=>setTimeout(resolve,500))
assert.ok((await post('login',input)).next)
assert.ok((await post('verify',{code:code()})).ok)
await call('exit',{})
console.log('Fresh MFA sign-in passed')

