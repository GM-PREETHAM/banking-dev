import {chromium} from 'playwright-core'
import assert from 'node:assert/strict'
import {randomUUID,createHmac} from 'node:crypto'
import {readFileSync} from 'node:fs'
import {execFileSync} from 'node:child_process'
const url=process.env.AROHA_URL||'http://127.0.0.1:18080'
const browser=await chromium.launch({channel:'msedge',headless:true})
const errors=[]
async function page(){
 const p=await browser.newPage({viewport:{width:1280,height:820}})
 p.setDefaultTimeout(7500)
 p.on('pageerror',e=>errors.push(e.message))
 await p.goto(url)
 await p.getByText('Welcome back',{exact:true}).waitFor()
 return p
}
const click=(p,text)=>p.getByRole('button',{name:text,exact:true}).click()
async function shot(p,name,width){
 await p.setViewportSize({width,height:820})
 await p.evaluate(()=>document.fonts.ready)
 assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),name)
 await p.screenshot({path:'../.tools/'+name+'.png',fullPage:true})
}
const step=()=>Math.floor(Date.now()/30000)
function otp(secret){
 const bits=[...secret].map(s=>'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(s).toString(2).padStart(5,'0')).join('')
 const key=Buffer.from(bits.match(/.{8}/g).map(s=>parseInt(s,2)))
 const b=Buffer.alloc(8);b.writeBigInt64BE(BigInt(step()))
 const d=createHmac('sha1',key).update(b).digest()
 return String((d.readUInt32BE(d[19]&15)&2147483647)%1000000).padStart(6,'0')
}
async function next(old){
 while(step()===old || Date.now()%30000>26500)await new Promise(r=>setTimeout(r,500))
}
async function enroll(p,role){
 const login='qa-'+randomUUID().slice(0,10),password=randomUUID()
 await click(p,'Create a demo account')
 await p.fill('#login',login);await p.fill('#password',password)
 if(role){
 const invitation=execFileSync('powershell.exe',['-NoProfile','-ExecutionPolicy','Bypass','-File','../invite.ps1','-Role',role],{encoding:'utf8',windowsHide:true}).trim().split(/\s+/).at(-1)
 await p.locator('summary').click();await p.fill('[name=invitation]',invitation)
 }
 await click(p,'Set up authenticator')
 const secret=await p.locator('code').innerText()
 await p.getByRole('img',{name:'Authenticator setup QR code'}).waitFor()
 if(!role)await shot(p,'enroll',1280)
 await next(-1)
 const last=step()
 await p.fill('#code',otp(secret));await click(p,'Verify code')
 await p.getByText('Save your recovery key').waitFor()
 const recovery=await p.locator('code').innerText()
 await click(p,'I saved my key')
 return {login,password,secret,recovery,last}
}
try{
 const p=await page()
 await shot(p,'desktop',1280);await shot(p,'mobile',375)
 await click(p,'Toggle theme');await shot(p,'night',375)
 await p.reload();await p.locator('.night').waitFor();await click(p,'Toggle theme')
 if(process.argv.includes('--kyc')){
  const a=await enroll(p)
  assert.equal((await p.request.get(url+'/api/cases')).status(),403)
  await click(p,'Profile');await p.getByText('Complete your profile').click()
  await shot(p,'profile',375)
  const name='Demo '+Array.from(a.login.slice(3),x=>String.fromCharCode(65+x.charCodeAt(0)%26)).join('')
  for(const [field,value] of Object.entries({name,dob:'1998-10-20',address:'12 Sample Road Bengaluru',pin:'560001'}))await p.fill('[name='+field+']',value)
  await p.check('[name=consent]');await click(p,'Submit for review')
  await p.locator('.kyc summary').filter({hasText:'Awaiting review'}).waitFor()
  const staff=await page()
  await enroll(staff,'STAFF');await click(staff,'Verification')
  assert.equal((await staff.request.get(url+'/api/kyc')).status(),403)
  for(const decision of ['Request changes','Approve demo']){
   await click(staff,'Refresh verification')
   const entry=staff.locator('.kyc summary').filter({hasText:name})
   await entry.click()
   if(decision==='Request changes')await staff.fill('details[open] [name=note]','Please confirm the address')
   await click(staff,decision)
   await entry.waitFor({state:'detached'})
   await click(p,'Refresh verification')
   if(decision==='Request changes'){
    await p.getByText('Staff feedback · Please confirm the address').waitFor()
    assert.equal(await p.inputValue('[name=dob]'),'1998-10-20');await p.fill('[name=address]','15 Sample Road Bengaluru')
    await p.check('[name=consent]');await click(p,'Submit for review')
    await p.locator('.kyc summary').filter({hasText:'Awaiting review'}).waitFor()
   }
  }
  await p.reload();await click(p,'Profile')
  await p.locator('.kyc summary').filter({hasText:'Demo verified'}).waitFor()
  await click(p,'Overview')
  const view=async t=>(await t.request.get(url+'/api/bank')).json()
  async function cmd(t,action,fields={},fail=false){
   const token=(await (await t.request.get(url+'/api/token')).json()).token
   const result=await t.request.post(url+'/api/bank',{headers:{'X-CSRF-TOKEN':token},data:{key:randomUUID(),action,...fields}})
   const body=await result.json()
   assert.ok(fail?body.error:body.ok,action+' '+JSON.stringify(body))
  }
  await click(p,'Open Savings');await click(p,'Confirm request')
  await p.getByText('Saved · Open').waitFor()
  await cmd(p,'Open',{target:'Current'})
  const [source,target]=(await view(p)).accounts.map(x=>x.account_number)
  await cmd(p,'Activate',{source},true)
  for(const number of [source,target])await cmd(staff,'Activate',{source:number})
  const key=randomUUID()
  await cmd(p,'Deposit',{source,amount:'60000',key})
  await cmd(p,'Deposit',{source,amount:'60000',key},true)
  await cmd(staff,'Approve',{ref:key})
  await cmd(staff,'Approve',{ref:key},true)
  await cmd(staff,'Freeze',{source})
  await cmd(p,'FD',{source,amount:'10'},true)
  await cmd(staff,'Unfreeze',{source})
  await cmd(p,'FD',{source,amount:'61000'},true)
  for(const action of ['FD','RD','Loan'])await cmd(p,action,{source,amount:'1000'})
  const loan=(await view(p)).orders.find(o=>o.operation==='Loan')
  await cmd(staff,'Approve',{ref:loan.id});await cmd(p,'Repay',{source,ref:loan.id})
  await click(p,'Overview');await p.getByText('₹58,000.00').first().waitFor()
  await shot(p,'suite-mobile',375);await shot(p,'suite',1280)
  await click(staff,'Accounts');await shot(staff,'branch',1280)
  console.log('Account lifecycle, deposit, replay denial, overdraft denial, FD, RD, loan and repayment passed')
  await next(a.last)
  const last=step()
  await cmd(p,'Transfer',{source,target,amount:'2100.01',code:otp(a.secret)})
  await click(p,'Payments');await p.getByText('Add a payee').click()
  await p.fill('[name=name]','Nobody');await p.fill('[name=payee]','999999999999')
  await click(p,'Save payee');await click(p,'Confirm request')
  await p.getByText('Enter another active demo account.').waitFor()
  await cmd(p,'Save payee',{target:source,name:'Me'},true)
  await click(p,'Statement')
  const [pdf]=await Promise.all([p.waitForEvent('download'),click(p,'Download PDF')])
  assert.equal(readFileSync(await pdf.path()).subarray(0,5).toString(),'%PDF-')
  await click(p,'Overview');await p.locator('.flow .bar.in').last().waitFor()
  await p.locator('.flow .month').last().hover();await p.locator('.flow .tip').getByText('In ₹61,000.00').waitFor()
  await shot(p,'flow-mobile',375);await p.setViewportSize({width:1280,height:820})
  console.log('Payee checks, PDF statement and monthly chart passed')
  const admin=await page();await enroll(admin,'ADMIN')
  await admin.getByText('Trial balance · INR').waitFor()
  await shot(admin,'reports',1280)
  const security=await page();await enroll(security,'SECURITY')
  await security.getByText('High value Deposit · '+key).waitFor()
  assert.equal((await security.request.get(url+'/api/bank')).status(),403)
  await next(last)
  const ref=randomUUID()
  await cmd(p,'Withdrawal',{source,amount:'100',key:ref,code:otp(a.secret)})
  await cmd(staff,'Approve',{ref})
  const balances=(await view(p)).accounts.map(x=>x.balance)
  assert.deepEqual(balances,[55799.99,2100.01])
  const trial=(await view(admin)).trial
  assert.equal(trial.reduce((s,r)=>s+Math.round(r.net*100),0),0)
  console.log('Transfer, withdrawal, admin reports, risk detection, trial balance passed')
  assert.deepEqual(errors,[])
  console.log('KYC return, correction, approval, persistence and access boundaries passed')
 }else if(process.argv.includes('--layout')){
  await shot(p,'compact',320)
  await click(p,'Create a demo account')
  await shot(p,'registration',390)
  assert.deepEqual(errors,[])
  console.log('Layout passed')
 }else{
 const a=await enroll(p)
 await p.getByText('Your accounts').waitFor()
 assert.equal((await p.request.get(url+'/api/alerts')).status(),403)
 await click(p,'Security');await shot(p,'sessions',375)
 for(const channel of ['email','mobile']){
 await p.selectOption('.center select',channel)
 await p.fill('[name=address]',channel==='email'?'demo@example.test':'0000012345')
 await click(p,'Create local code')
 await p.locator('[name=code]').first().waitFor()
 await p.getByRole('button',{name:'Confirm code'}).waitFor()
 const value=readFileSync('../.tools/demo-'+channel+'.txt','utf8').split(' ').at(-1)
 await p.locator('[name=code]').first().fill(value);await click(p,'Confirm code')
 await p.getByText('Demo code confirmed.').waitFor()
 }
 console.log('Responsive, MFA enrollment, customer access boundary and both local contacts passed')
 const q=await page()
 await next(a.last)
 await q.fill('#login',a.login);await q.fill('#password',a.password);await click(q,'Continue')
 await q.fill('#code',otp(a.secret));const last=step();await click(q,'Verify code')
 await q.getByText('Your accounts').waitFor()
 await p.reload();await click(p,'Security');await click(p,'Sign out device')
 await p.getByText('Session list updated.').waitFor()
 assert.equal((await q.request.get(url+'/api/me')).status(),401)
 console.log('Second session revocation passed')
 await q.reload();await click(q,'Forgot password?')
 await q.fill('#login',a.login);await q.fill('#password',randomUUID());await q.fill('[name=recovery]',a.recovery)
 await next(last)
 await q.fill('[name=code]',otp(a.secret));await click(q,'Reset password')
 await q.getByText('Save your recovery key').waitFor()
 assert.notEqual(await q.locator('code').innerText(),a.recovery)
 assert.equal((await p.request.get(url+'/api/me')).status(),401)
 console.log('Recovery, key rotation, existing session denial passed')
 for(const role of ['STAFF','ADMIN','SECURITY']){
 const t=await page();await enroll(t,role)
 await t.getByText(role==='STAFF'?'Branch overview':role==='ADMIN'?'Administration':'Security inbox',{exact:true}).waitFor()
 assert.equal((await t.request.get(url+'/api/alerts')).status(),role==='STAFF'?403:200)
 if(role==='SECURITY'){
 await t.getByText('Password recovered',{exact:true}).first().waitFor()
 await t.locator('.row').filter({hasText:a.login}).getByRole('button').first().click()
 await t.locator('.row').filter({hasText:a.login}).first().waitFor({state:'hidden'})
 }
 await click(t,'Sign out');await t.getByText('Welcome back').waitFor()
 console.log(role+' role passed')
 }
 assert.deepEqual(errors,[])
 }
}finally{await browser.close()}





