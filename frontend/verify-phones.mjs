// Two customers on two phone-sized browsers pay each other on a local copy: node verify-phones.mjs
import {chromium} from 'playwright-core'
import assert from 'node:assert/strict'
import {randomUUID,createHmac} from 'node:crypto'
import {readFileSync,mkdirSync} from 'node:fs'
import {execFileSync} from 'node:child_process'
const url=process.env.AROHA_URL||'http://127.0.0.1:18080',shots='../.tools/phones/';mkdirSync(shots,{recursive:true})
const browser=await chromium.launch({channel:'msedge',headless:true}),errors=[]
const click=(p,t)=>p.getByRole('button',{name:t,exact:true}).click()
const step=()=>Math.floor(Date.now()/30000)
function otp(secret){
 const bits=[...secret].map(s=>'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(s).toString(2).padStart(5,'0')).join('')
 const b=Buffer.alloc(8);b.writeBigInt64BE(BigInt(step()))
 const d=createHmac('sha1',Buffer.from(bits.match(/.{8}/g).map(s=>parseInt(s,2)))).update(b).digest()
 return String((d.readUInt32BE(d[19]&15)&2147483647)%1000000).padStart(6,'0')
}
const words=/\bdemo\b|simulat|sandbox|not real money|licensed bank/i
async function clean(p,where){const t=await p.locator('body').innerText();assert.ok(!words.test(t),where+': '+t.match(words)?.[0])}
async function shot(p,name){
 await p.evaluate(()=>document.fonts.ready)
 assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),name+' fits')
 await p.screenshot({path:shots+name+'.png'})
}
async function enroll(role,size){
 const p=await (await browser.newContext({viewport:size,acceptDownloads:true})).newPage();p.setDefaultTimeout(20000);p.on('pageerror',e=>errors.push(e.message))
 await p.goto(url);await p.getByText('Welcome back',{exact:true}).waitFor();await clean(p,'sign-in')
 await click(p,'Create an account');await p.fill('#login','qa-'+randomUUID().slice(0,10));await p.fill('#password',randomUUID())
 if(role){await p.locator('summary').click();await p.fill('[name=invitation]',execFileSync('powershell.exe',['-NoProfile','-ExecutionPolicy','Bypass','-File','../invite.ps1','-Role',role],{encoding:'utf8',windowsHide:true}).trim().split(/\s+/).at(-1))}
 await clean(p,'sign-up');await click(p,'Set up authenticator');p.secret=await p.locator('code').innerText().catch(async e=>{throw Error('Sign-up stopped: '+await p.locator('.panel').innerText()+e.message)})
 if(Date.now()%30000>26000)await p.waitForTimeout(4500)
 p.used=step();await p.fill('#code',otp(p.secret));await click(p,'Verify code');await click(p,'I saved my key');return p
}
async function code(p){while(step()<=p.used||Date.now()%30000>26000)await p.waitForTimeout(400);p.used=step();return otp(p.secret)}
const view=async p=>(await p.request.get(url+'/api/bank')).json()
async function send(p,path,data){
 const {token}=await (await p.request.get(url+'/api/token')).json()
 const r=await (await p.request.post(url+'/api/'+path,{headers:{'X-CSRF-TOKEN':token},data})).json();assert.ok(!r.error,path+' '+r.error)
}
const cmd=(p,action,fields={})=>send(p,'bank',{key:randomUUID(),action,...fields})
const confirm=async(p,pin)=>{if(pin)await p.fill('dialog [name=pin]',pin);await click(p,'Confirm request')}
const PIN='482915',size={width:390,height:844}
try{
 const [asha,ravi,staff,admin]=await Promise.all([enroll(null,size),enroll(null,size),enroll('STAFF',{width:1280,height:820}),enroll('ADMIN',{width:1280,height:820})])
 const people=[[asha,'Asha Rao','asha.'],[ravi,'Ravi Kumar','ravi.']]
 for(const [p,name] of people){
  await send(p,'kyc',{name,dob:'1998-10-20',address:'12 Sample Road',pin:'560001',evidence:'Passport',consent:true})
  const cases=await (await staff.request.get(url+'/api/cases')).json();await send(staff,'cases',{id:cases.find(c=>c.full_name===name).id,state:'verified',note:''})
  await cmd(p,'Open',{target:'Savings'});p.account=(await view(p)).accounts[0].account_number;await cmd(staff,'Activate',{source:p.account})
 }
 const ref=randomUUID();await cmd(asha,'Deposit',{key:ref,source:asha.account,amount:'600000'});await cmd(staff,'Approve',{ref})
 await Promise.all(people.map(async([p,name,id])=>{
  await p.reload();await p.getByText('Hello, '+name).waitFor()
  await p.fill('form [name=id]',id+p.account.slice(-4));await p.fill('form [name=pin]',PIN);await p.fill('form [name=again]',PIN);await click(p,'Set up')
  await p.fill('dialog [name=code]',await code(p));await click(p,'Confirm request');await p.getByText('Saved · Set up payments').waitFor()
 }))
 console.log('Two customers set up pay IDs and PINs')
 await shot(asha,'home');await ravi.waitForTimeout(1200)
 // Scan Ravi's QR code from a picture, check the name, and refuse a wrong PIN.
 await click(ravi,'Receive');await ravi.getByRole('img',{name:'Your payment QR code'}).waitFor();await shot(ravi,'receive')
 const qr=await ravi.getByRole('img',{name:'Your payment QR code'}).screenshot();await click(ravi,'Close panel')
 await click(asha,'Scan & pay');await asha.setInputFiles('.sheet [type=file]',{name:'code.png',mimeType:'image/png',buffer:qr})
 await asha.locator('.person').getByText('Ravi Kumar').waitFor();await asha.fill('.sheet [name=amount]','2500');await asha.fill('.sheet [name=note]','Rent share');await shot(asha,'pay')
 await click(asha,'Review payment');await confirm(asha,'999111');await asha.getByText('Wrong PIN.').waitFor();assert.equal((await view(ravi)).accounts[0].balance,0)
 let refreshed=0;ravi.on('framenavigated',()=>refreshed++)
 const start=Date.now();await confirm(asha,PIN);await asha.getByText('Payment successful').waitFor()
 await ravi.locator('.toast').getByText('You received ₹2,500.00 from Asha Rao.').waitFor();await ravi.locator('article .total').getByText('₹2,500.00').waitFor();const took=Date.now()-start
 assert.equal(refreshed,0);await shot(ravi,'received');await clean(asha,'receipt');await shot(asha,'receipt')
 const [slip]=await Promise.all([asha.waitForEvent('download'),click(asha,'Download receipt')]);assert.ok(!words.test(readFileSync(await slip.path(),'latin1')),'receipt PDF');await click(asha,'Close')
 console.log('QR payment arrived on the other phone without a refresh in '+took+' ms')
 // Ravi asks for money, and Asha pays the request.
 await click(ravi,'Request money');await ravi.fill('.sheet [name=id]',(await view(asha)).payId);await click(ravi,'Continue');await ravi.fill('.sheet [name=amount]','750');await click(ravi,'Review request');await confirm(ravi)
 await asha.getByText('Ravi Kumar asked for ₹750.00').waitFor();await click(asha,'Pay');await confirm(asha,PIN);await asha.getByText('Payment successful').waitFor();await click(asha,'Close')
 await ravi.locator('article .total').getByText('₹3,250.00').waitFor();console.log('Money request paid')
 // A large transfer to another bank waits for staff.
 await click(asha,'Bank transfer');await asha.fill('.sheet [name=name]','Meera Nair');await asha.fill('.sheet [name=number]','501000123456');await asha.fill('.sheet [name=ifsc]','abcd0123456');await click(asha,'Save account');await confirm(asha);await asha.getByText('Saved · Save beneficiary').waitFor()
 await click(asha,'Bank transfer');await click(asha,'RTGS');await asha.fill('.sheet [name=amount]','300000');await shot(asha,'bank-transfer');await click(asha,'Review payment');await asha.fill('dialog [name=code]',await code(asha));await click(asha,'Confirm request');await asha.getByText('Waiting for staff approval').waitFor();await click(asha,'Close')
 await click(staff,'Requests');await staff.getByRole('button',{name:'Approve',exact:true}).first().click();await confirm(staff);await asha.locator('.toast').getByText('was completed').waitFor()
 await click(asha,'Pay bills');await asha.fill('.sheet [name=number]','9000000001');await asha.fill('.sheet [name=amount]','299');await click(asha,'Review payment');await confirm(asha,PIN);await asha.getByText('Payment successful').waitFor();await click(asha,'Close')
 assert.equal((await view(asha)).accounts[0].balance,600000-2500-750-300000-299);console.log('RTGS with approval and bill payment passed')
 // A loan application that fits, and one that does not.
 await click(asha,'Loans');await asha.getByLabel('Loan amount').fill('900000');await asha.fill('[name=purpose]','Buying a scooter');await asha.fill('[name=income]','20000');await click(asha,'Review application');await confirm(asha);await asha.getByText(/more than your income allows/).waitFor()
 await asha.getByLabel('Loan amount').fill('60000');await shot(asha,'loan');await click(asha,'Review application');await confirm(asha);await asha.getByText('Saved · Loan').waitFor()
 await click(staff,'Refresh banking');await staff.locator('.application').first().waitFor();await staff.getByRole('button',{name:'Approve',exact:true}).first().click();await confirm(staff);await staff.getByText('Saved · Approve').waitFor()
 await click(asha,'Refresh banking');await asha.getByText('Repayment plan').first().waitFor();console.log('Loan refused over the income limit, and approved within it')
 await click(asha,'Statement');const [pdf]=await Promise.all([asha.waitForEvent('download'),click(asha,'Download PDF')]);const paper=readFileSync(await pdf.path(),'latin1');assert.ok(paper.includes('Account statement for Asha Rao')&&!words.test(paper),'statement PDF')
 await click(admin,'End of day');await click(admin,'Close 1 day');await confirm(admin);await admin.getByText('The books balance.').waitFor();assert.ok((await view(admin)).checks.every(c=>c.ok))
 for(const [p,tabs] of [[asha,['Home','Payments','Products','Statement','Profile','Security']],[staff,['Accounts','Requests','Verification','Security']],[admin,['Reports','End of day','Reversals','Risk alerts','Activity','Security']]])
  for(const t of tabs){await click(p,t);await p.waitForTimeout(350);await clean(p,t);if(p===asha)await shot(p,'tab-'+t.toLowerCase())}
 assert.equal(await asha.getByRole('note').count(),0);assert.deepEqual(errors,[]);console.log('No notice or test wording on any screen, receipt or statement')
}finally{await browser.close()}
