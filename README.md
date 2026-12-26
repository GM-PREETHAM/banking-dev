# Aroha Bank • Integrated banking sandbox

Use fictional IDs and unique demo credentials only. On a new computer, follow First-time setup below first. Run docker compose up -d --wait and powershell -NoProfile -File ./start-api.ps1 from banking-dev. Visit http://127.0.0.1:18080/ after startup. Rebuild frontend/dist with npm.cmd run build in frontend after UI changes.

Choose Create a demo account. Enter an ID of 4–40 letters, digits, periods, hyphens or underscores and a 15–128 character password. Add the displayed secret manually in a time-based authenticator (SHA1, six digits, 30 seconds). Confirm with the current code. A rejected enrollment requires a new setup key. Each code works once, so wait for a new one before another login. The previous 30-second code is also accepted to allow for slow typing or small clock drift. Keep .env private and intact. Loss of AROHA_KEY prevents existing logins. Save the recovery key shown once after registration. Forgot password requires that key plus a fresh authenticator code. A reset rotates the key and revokes all sessions. Existing accounts can generate a key under Security. Lost authenticator recovery is unavailable.

Public enrollment creates customers only. Balances are calculated from simulated journal entries. Identity and security events persist in PostgreSQL. Sessions and the 15-attempt per minute shared limiter are single-process. The local HTTP server has no TLS. Do not deploy or expose it. Use separate secrets management, TLS, secure cookies, distributed throttling, authenticator recovery and independent review before considering real use.

node smoke.mjs exercises the running server and leaves one random demo customer per run.

## First-time setup

You need Windows, Docker Desktop, Node.js 24 and Eclipse Temurin JDK 21 installed in its default folder. Start Docker Desktop, then run these steps in one PowerShell window from banking-dev.

1. Create a private .env with random local secrets. Do this once and keep the file. The database keeps its first password, and existing logins need the same AROHA_KEY.

```powershell
if (Test-Path .env) { throw '.env already exists. Keep it.' }
function New-Bytes($n) { $b = New-Object byte[] $n; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); ,$b }
function New-Password { [BitConverter]::ToString((New-Bytes 24)).Replace('-','') }
@("POSTGRES_PASSWORD=$(New-Password)", "REDIS_PASSWORD=$(New-Password)", "AROHA_KEY=$([Convert]::ToBase64String((New-Bytes 32)))") | Set-Content .env -Encoding ascii
```

2. Start the database.

```powershell
docker compose up -d --wait
```

3. Build the web pages.

```powershell
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend run build
```

4. Build the server. This downloads Maven and runs the backend tests.

```powershell
$env:JAVA_HOME = (Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory -Filter 'jdk-21*')[0].FullName
$env:POSTGRES_PASSWORD = ((Get-Content .env | Where-Object { $_ -match '^POSTGRES_PASSWORD=' }) -split '=',2)[1]
.\backend\mvnw.cmd -f backend/pom.xml package
```

If this stops with "Cannot start maven from wrapper", use another temporary folder and run step 4 again in the same window.

```powershell
$env:TEMP = $env:TMP = (New-Item -ItemType Directory -Force .tools\tmp).FullName
```

5. Start the app and open http://127.0.0.1:18080/.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File ./start-api.ps1
```

After that, double-click Start Aroha Bank.cmd to start everything. If Windows blocks scripts, use the command in step 5 instead.

## Local access and testing

From banking-dev, a trusted operator with local Docker database access can run powershell -File ./invite.ps1 -Role STAFF (or ADMIN or SECURITY). Protect the single-use code like a password. It expires in 15 minutes. Open Create a demo account, expand Have a staff invitation and enter the code before enrollment. All roles use the same login form and TOTP. Staff manage the shared demo branch. ADMIN and SECURITY share the security inbox. Reviewers cannot clear their own alerts. Privileged identities currently share the demo customer identity table.

Security lists active browser sessions and allows remote logout. Browser labels are derived from user-agent strings and do not establish device identity. The server limits inactivity to 10 minutes and caps sessions at eight hours. Account alerts cover repeated failures, new browser labels and password resets. High-value and rapid requests generate alerts.

Contact confirmation uses fictional @example.test addresses and 00000-prefixed ten-digit numbers only. The latest two-minute code per channel is written to .tools/demo-email.txt or .tools/demo-mobile.txt. Files can retain expired codes. No messages are sent. These flags have no authentication or recovery authority.

Run node verify.mjs from frontend with Edge installed for local browser integration tests. This creates fictional records including role accounts, reviews a test alert and replaces the simulated outbox files. Use --layout to capture only public screens. Screenshots are stored in .tools. Run test suites separately to avoid the shared local rate limit.

## Development

Import backend/pom.xml in Spring Tools as an existing Maven project. Use Java 21, the local profile and POSTGRES_PASSWORD from the private .env. Keep this file out of Git. After editing Java, rebuild from banking-dev with the local PostgreSQL container running.

```powershell
$env:JAVA_HOME = (Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory -Filter 'jdk-21*')[0].FullName
$env:POSTGRES_PASSWORD = ((Get-Content .env | Where-Object { $_ -match '^POSTGRES_PASSWORD=' }) -split '=',2)[1]
$env:AROHA_KEY = ((Get-Content .env | Where-Object { $_ -match '^AROHA_KEY=' }) -split '=',2)[1]
$env:SPRING_PROFILES_ACTIVE = 'local'
.\.tools\apache-maven-3.10.2\bin\mvn.cmd -f backend/pom.xml package
```

The package command also runs the backend tests (approvals, overdrafts, simultaneous requests, transfers, loan and deposit terms, account status and sign-in lockout). They need the PostgreSQL container and use a separate aroha_test schema, so demo data is not touched. Close the server window before rebuilding, because Windows locks the running JAR.

The project-local Maven distribution is ignored by Git. On another computer use the backend Maven wrapper. Run npm.cmd ci and npm.cmd run build in frontend to reproduce the web build.

## Storage

Flyway manages aroha_phase1 in banking on 127.0.0.1 port 15432. Each account references one customer, one branch and one currency. Each staff member references one branch. INR has two decimal places. No balance is writable. Future journal entries must balance in each currency, use exact amounts in minor units and support unique request references and reversals. Redis is reserved for later sessions.

## Conversion

frontend/rates.json is a dated snapshot from https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/inr.min.json . The app filters positive rates by browser-supported currencies. Estimates use amount × target rate ÷ source rate. Country shortcuts use Windows region data and may omit territories or secondary currencies. No live quotes, fees, settlement or payment instructions. Review and refresh the snapshot before relying on estimates.



## Phase 3 • Fictional KYC workflow

Use Complete your profile to submit simulated details. Staff with a STAFF invitation review the shared queue, request corrections with feedback or approve a demo. Refresh the status using the circular arrow. Decisions and revisions persist. A verified demo profile cannot be edited. No document scans, government identifiers or real verification services are used. All staff in this single-branch demo share the pending queue. Never enter sensitive data.

Run node verify.mjs --kyc from frontend against the running app to test with four new fictional identities. Test records remain in the database.


## Phases 4–11 • Integrated demo

Start Docker Desktop, then in banking-dev run docker compose up -d --wait and powershell -NoProfile -File ./start-api.ps1. Open http://127.0.0.1:18080/. Use separate browser profiles for simultaneous roles. The same browser profile shares cookies across tabs.

1. Register as customer and save your recovery key. Submit fictional information in Profile.
2. Generate a one-use invitation with powershell -File ./invite.ps1 -Role STAFF. Use Create a demo account and expand the invitation field in another browser profile. Enroll a separate authenticator entry. In Verification approve the pending KYC.
3. Refresh customer Overview, request Savings or Current. Staff activate in Accounts. Each customer can hold one live account of each type.
4. Customer Payments submits cash requests. Staff approve or decline under Requests. Withdrawal funds are checked again at approval and are not reserved. Transfers are immediate to another active demo account. Withdrawals and transfers need a fresh TOTP. Export customer Statement as CSV.
5. Products simulate zero-interest 90-day terms. Loans require approval and full manual repayment. FD locks principal. RD has equal contributions at inception and after 30 and 60 days. Collect manually from day 90 after all contributions. No automatic scheduling, interest, underwriting, default handling or early redemption.
6. ADMIN invitations enable report CSV exports, recent actions and the alert inbox. SECURITY invitations enable alert review. High-value requests from INR 50,000 and three requests within five minutes create review alerts. These rules do not establish fraud or prevent all suspicious transfers.

The journal stores one positive exact decimal amount per debit/credit pair. The posting view presents debit as negative and credit as positive. Writes use one transaction and a shared PostgreSQL advisory lock for the demo. Repeated command UUIDs are rejected. This design is for one local branch, not high throughput or real funds. No external payment rails, live rates, reversals, regulatory reporting or audited production controls.

Run node verify.mjs --kyc from frontend to repeat the integrated test. This creates persistent synthetic data including cash, product and transfer entries. The suite uses Edge for workflows and authenticated API requests for financial assertions. Backend tests cover maturity, simultaneous requests, transfers between customers and account closure. Heavy load and export downloads need further testing. Set AROHA_URL to run smoke.mjs or verify.mjs against another local port.
