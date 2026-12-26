# Aroha Bank

[![Tests](https://github.com/GM-PREETHAM/banking-dev/actions/workflows/tests.yml/badge.svg)](https://github.com/GM-PREETHAM/banking-dev/actions/workflows/tests.yml)

A banking demo that runs on your own computer. Customers open accounts, move money and take out loans. Staff approve requests, and administrators see the books balance. All money is simulated.

![Customer overview with balance, accounts and monthly money in and out](docs/overview.png)

## Features

- **Double-entry ledger.** Balances are calculated from an append-only journal that the database refuses to edit or delete.
- **Two-step sign-in.** Passwords use Argon2. Authenticator codes work once, and setup is a QR code scan.
- **Four roles.** Customers, staff, administrators and security reviewers each see their own screens. Nobody can approve their own request.
- **Payments.** Deposits, withdrawals, instant transfers and saved payees. Money leaving an account by withdrawal or transfer needs a fresh code.
- **Loans and deposits.** Loans, fixed deposits and recurring deposits with simple interest.
- **Statements and reports.** PDF and CSV statements, a monthly chart and a trial balance.
- **Risk alerts.** High-value payments, rapid requests, repeated failed sign-ins and new browsers are flagged for review.

| Payments and saved payees | Staff approvals |
|---|---|
| ![Transfer form with a saved payee](docs/payments.png) | ![Staff list of requests to approve](docs/staff.png) |
| **Authenticator setup** | **Dark mode** |
| ![QR code for authenticator setup](docs/authenticator.png) | ![Customer overview in dark mode](docs/overview-dark.png) |

## Built with

Java 21, Spring Boot 4, Spring Security, PostgreSQL 17 and Flyway on the server. React 19, TypeScript and Vite in the browser. Tests use JUnit and Playwright.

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

## Try it

Use made-up details only. Open a private browser window for the second user, because tabs in one window share a sign-in.

1. Choose Create a demo account, scan the QR code with an authenticator app and enter the current code. Save the recovery key, which is shown once.
2. Submit made-up details under Profile.
3. Create a staff invitation. In the private window, create another account and enter it under Have a staff invitation. Each invitation works once and lasts 15 minutes. Use ADMIN or SECURITY for the other roles.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File ./invite.ps1 -Role STAFF
```

4. As staff, approve the profile under Verification.
5. As the customer, refresh and open a Savings account. As staff, activate it under Accounts.
6. As the customer, request a deposit under Payments. As staff, approve it under Requests.

## Tests

The backend tests cover approvals, overdrafts, simultaneous requests, transfers, interest, payees, account status and sign-in lockout. GitHub runs them and builds the web pages on every push.

With the app running and Edge installed, these check it end to end. Leave a minute between them because sign-in attempts are limited. They add made-up records to the database.

```powershell
node smoke.mjs
```

```powershell
Set-Location frontend; node verify.mjs; Set-Location ..
```

```powershell
Set-Location frontend; node verify.mjs --kyc; Set-Location ..
```

Add --layout to capture only the public screens. Set AROHA_URL to test another local port. Screenshots are stored in .tools.

## Limits

This is a sandbox, not a bank. Do not put it online or enter real details. It has no HTTPS, and one limit of 15 sign-in or payment-code attempts a minute is shared by everyone. It would also need managed secrets, secure cookies, recovery for a lost authenticator and an independent security review.

## Technical notes

### Where the banking rules live

| Class | Job |
|---|---|
| Bank | API entry point. Checks the role, blocks repeated requests and runs one change at a time |
| Ledger | Journal entries and balances |
| Payments | New accounts, cash requests, transfers, new products and alerts |
| Products, Interest | Repayments, installments, maturity and interest |
| Payees | Saved transfer recipients |
| StaffDesk | Account status and approvals |
| BankView | Read-only data for each screen |

### Money and interest

- Amounts are exact decimals in INR. Each journal row has one debit and one credit, and every change happens in one transaction under a shared PostgreSQL lock. That suits one local branch, not high volume.
- Withdrawal funds are checked again at approval and are not reserved.
- Products run for 90 days with simple interest on a 365-day year: loans 10%, fixed deposits 6.5%, recurring deposits 6%. A product keeps the rate it was opened with, and products opened before interest was added stay at zero.
- Loans charge interest for the days held and are repaid in full. Recurring deposits take equal payments on days 0, 30 and 60, and earn interest from those scheduled dates even if a payment is late.
- Deposits are collected by hand from day 90. There is no early withdrawal, automatic payment or default handling.

### Sign-in and sessions

- Login IDs have 4 to 40 characters and passwords 15 to 128. Codes use SHA1, six digits and 30 seconds. The previous code is also accepted, for slow typing or small clock drift.
- A password reset needs the recovery key and a fresh code, and signs out every session. Keep .env, because existing logins need its AROHA_KEY.
- Sessions end after 10 minutes without activity or eight hours in total. Browser names come from the user agent and do not prove which device it is.
- Contact checks accept only @example.test addresses and numbers starting 00000. Codes are written to .tools, and nothing is sent.

### Profile checks

Staff share one queue and can approve a profile or ask for changes. No documents or identity numbers are collected, and an approved profile cannot be edited.

### Storage

Flyway manages the aroha_phase1 schema in PostgreSQL on 127.0.0.1 port 15432. Redis is included for future use and holds no data yet.

### Currency converter

frontend/rates.json is a dated snapshot from https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/inr.min.json . The app filters positive rates by browser-supported currencies. Estimates use amount × target rate ÷ source rate. Country shortcuts use Windows region data and may omit territories or secondary currencies. No live quotes, fees, settlement or payment instructions. Review and refresh the snapshot before relying on estimates.

### Rebuilding after changes

Import backend/pom.xml in Spring Tools as an existing Maven project. Use Java 21, the local profile and POSTGRES_PASSWORD from the private .env. Keep this file out of Git. After editing Java, rebuild from banking-dev with the local PostgreSQL container running.

```powershell
$env:JAVA_HOME = (Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory -Filter 'jdk-21*')[0].FullName
$env:POSTGRES_PASSWORD = ((Get-Content .env | Where-Object { $_ -match '^POSTGRES_PASSWORD=' }) -split '=',2)[1]
$env:AROHA_KEY = ((Get-Content .env | Where-Object { $_ -match '^AROHA_KEY=' }) -split '=',2)[1]
$env:SPRING_PROFILES_ACTIVE = 'local'
.\.tools\apache-maven-3.10.2\bin\mvn.cmd -f backend/pom.xml package
```

The package command also runs the backend tests (approvals, overdrafts, simultaneous requests, transfers, loan and deposit terms, interest, payees, account status and sign-in lockout). They need the PostgreSQL container and use a separate aroha_test schema, so demo data is not touched. Close the server window before rebuilding, because Windows locks the running JAR.

The project-local Maven distribution is ignored by Git. On another computer use the backend Maven wrapper. Run npm.cmd ci and npm.cmd run build in frontend to reproduce the web build.
