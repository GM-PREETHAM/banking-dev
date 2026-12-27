// Checks the online demo through its HTTPS address: AROHA_URL=https://... node verify-online.mjs
import {chromium} from 'playwright-core'
import assert from 'node:assert/strict'
import {createHmac,randomUUID} from 'node:crypto'
const url=process.env.AROHA_URL
const browser=await chromium.launch({channel:'msedge',headless:true})
const context=()=>browser.newContext({ignoreHTTPSErrors:!!process.env.TEST_CERTIFICATE,viewport:{width:1280,height:820}})
const errors=[],click2=(p,name)=>p.getByRole('button',{name,exact:true}),click=(p,name)=>p.getByRole('button',{name,exact:true}).click()
const shot=async(p,name)=>{if(process.env.SHOTS){await p.evaluate(()=>document.fonts.ready);await p.screenshot({path:process.env.SHOTS+'/'+name+'.png'})}}
const view=async p=>(await p.request.get(url+'/api/bank')).json()
async function send(p,path,data){
 const {token}=await (await p.request.get(url+'/api/token')).json()
 return (await p.request.post(url+'/api/'+path,{headers:{'X-CSRF-TOKEN':token},data})).json()
}
try{
 const visitor=await context(),p=await visitor.newPage();p.setDefaultTimeout(15000);p.on('pageerror',e=>errors.push(e.message))
 const home=await p.goto(url)
 assert.match(home.headers()['strict-transport-security']||'',/max-age/)
 await p.getByRole('note').first().waitFor();await click2(p,'View as customer').waitFor()
 await shot(p,'online-home')
 await p.setViewportSize({width:320,height:700});assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));await shot(p,'online-phone');await p.setViewportSize({width:1280,height:820})
 await click(p,'View as customer');await p.getByText('Hello, Ananya Rao').waitFor()
 const cookie=(await visitor.cookies()).find(c=>c.name==='__Host-AROHA')
 assert.ok(cookie.secure&&cookie.httpOnly&&cookie.sameSite==='Strict')
 await p.getByRole('note').first().waitFor();assert.equal(await p.getByRole('button',{name:'Security'}).count(),0)
 await p.locator('.flow .bar').first().waitFor();await shot(p,'online-customer')
 console.log('Notice, one-click sign-in, HTTPS headers and secure cookie passed')
 const before=(await view(p)).accounts.find(a=>a.kind==='Savings')
 await click(p,'Payments');await click(p,'Pay Ravi');await p.selectOption('[name=source]',before.account_number);await p.fill('.suite form [name=amount]','250')
 await click(p,'Review request');assert.equal(await p.locator('dialog [name=code]').count(),0);await click(p,'Confirm request');await p.getByText('Saved · Transfer').waitFor()
 assert.equal((await view(p)).accounts.find(a=>a.kind==='Savings').balance,before.balance-250)
 await p.getByLabel('Viewing as').selectOption('STAFF');await p.getByText('Branch overview').waitFor()
 await click(p,'Requests');await p.getByRole('button',{name:'Approve',exact:true}).first().click();await click(p,'Confirm request');await p.getByText('Saved · Approve').waitFor()
 await click(p,'Verification');await p.getByText('Meera Nair').first().waitFor()
 await p.getByLabel('Viewing as').selectOption('ADMIN');await p.getByText('Administration').waitFor()
 await click(p,'Reversals');await p.getByText('Cash was counted twice').waitFor();await click(p,'Approve reversal');await click(p,'Confirm request');await p.getByText('Nothing to review.').waitFor()
 await click(p,'End of day');await click(p,'Close 30 days');await click(p,'Confirm request');await p.getByText('Saved · End of day').waitFor({timeout:30000});await p.getByText('The books balance.').waitFor()
 assert.ok((await view(p)).checks.every(c=>c.ok));await shot(p,'online-admin')
 console.log('Transfer without a code, role switching, approval, reversal and end of day passed')
 for(const [path,data] of [['recovery',{code:'000000'}],['contact',{channel:'email',address:'a@example.test'}]])assert.ok((await send(p,path,data)).error,path)
 assert.deepEqual((await (await p.request.get(url+'/api/me')).json()).devices,[])
 const stranger=await (await context()).newPage()
 assert.match((await send(stranger,'register',{login:'someone-'+Date.now(),password:randomUUID()})).error,/closed/)
 assert.ok((await send(stranger,'login',{login:'demo-admin',password:randomUUID()})).error)
 assert.equal((await stranger.request.get(url+'/api/bank')).status(),401)
 console.log('Closed registration and protected shared accounts passed')
 // Two private visitors pay each other. The money appears on the second phone without a refresh.
 const phone=async name=>{const t=await (await context()).newPage();t.setDefaultTimeout(15000);t.on('pageerror',e=>errors.push(e.message));await t.setViewportSize({width:390,height:844});await t.goto(url);await t.fill('#name',name);await t.fill('[name=pin]','482915');await t.fill('[name=again]','482915');await click(t,'Open account');await t.getByText('Hello, '+name).waitFor();return t}
 const asha=await phone('Asha'),vikram=await phone('Vikram'),id=(await view(vikram)).payId
 await vikram.waitForTimeout(500);await click(asha,'Send money');await asha.fill('.sheet [name=id]',id);await click(asha,'Continue');await asha.fill('.sheet [name=amount]','500');await click(asha,'Review payment');await asha.fill('dialog [name=pin]','482915');await click(asha,'Confirm request');await asha.getByText('Payment successful').waitFor()
 await vikram.getByText('₹1,00,500.00').first().waitFor();await shot(vikram,'online-received')
 assert.equal((await view(vikram)).accounts.length,2);console.log('Two visitors paid each other live')
 if(process.env.OWNER_CODE){
  const o=await (await context()).newPage();o.setDefaultTimeout(15000);await o.goto(url)
  await click(o,'Owner sign-in');await click(o,'Create the owner account');await o.fill('#login','owner-check');await o.fill('#password',randomUUID())
  await o.getByText('Enter your owner code').click();await o.fill('[name=invitation]',process.env.OWNER_CODE);await click(o,'Set up authenticator')
  const secret=await o.locator('code').innerText(),bits=[...secret].map(s=>'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(s).toString(2).padStart(5,'0')).join('')
  const b=Buffer.alloc(8);b.writeBigInt64BE(BigInt(Math.floor(Date.now()/30000)))
  const d=createHmac('sha1',Buffer.from(bits.match(/.{8}/g).map(s=>parseInt(s,2)))).update(b).digest()
  await o.fill('#code',String((d.readUInt32BE(d[19]&15)&2147483647)%1000000).padStart(6,'0'));await click(o,'Verify code')
  await click(o,'I saved my key');await o.getByText('Administration').waitFor();assert.equal(await o.getByLabel('Viewing as').count(),0);await o.getByRole('button',{name:'Security'}).click();await o.getByText('Active sessions').waitFor()
  assert.equal(await o.getByText('Contact verification').count(),0)
  console.log('Owner account passed')
 }
 assert.deepEqual(errors,[])
}finally{await browser.close()}
