# Aroha Ledger

[![Tests](https://github.com/GM-PREETHAM/banking-dev/actions/workflows/tests.yml/badge.svg)](https://github.com/GM-PREETHAM/banking-dev/actions/workflows/tests.yml)

**Live demo: [aroha-ledger.onrender.com](https://aroha-ledger.onrender.com)**. Pick customer, staff or admin, with no sign-up. It sleeps when nobody is using it, so the first visit can take a minute or two.

A banking demo you can try online or run on your own computer. Customers open accounts, move money and take out loans. Staff approve requests, and administrators close each business day and see the books balance. All money is simulated.

![Customer overview with balance, accounts and monthly money in and out](docs/overview.png)

**[How it works](docs/how-it-works.md)** follows one payment from the click to the ledger, with diagrams.

## Features

- **Double-entry ledger.** Balances are calculated from an append-only journal that the database refuses to edit or delete.
- **Two-step sign-in.** Passwords use Argon2. Authenticator codes work once, and setup is a QR code scan.
- **Four roles.** Customers, staff, administrators and security reviewers each see their own screens. Nobody can approve their own request.
- **End-of-day processing.** An administrator closes the day, or 30 days at once. Savings interest is added, EMIs and scheduled payments are collected, deposits mature, and the ledger is checked against the product records.
- **Holds.** Money for a pending withdrawal or large transfer is locked until staff decide, so it cannot be spent twice.
- **Maker-checker.** Transfers of ₹50,000 or more to someone else wait for staff. Reversals are asked for by staff and decided by an administrator.
- **Reversals.** Mistakes are corrected with an opposite entry. The original always stays in the journal.
- **Fraud limits.** Daily transfer and withdrawal limits, and a lower limit for new recipients until the next business day.
- **Loans with EMIs.** Each installment is split into principal and interest, with a late fee when missed and early repayment.
- **Payments and deposits.** Transfers, saved payees, scheduled payments, fixed deposits and recurring deposits. Withdrawals, transfers and new schedules need a fresh code.
- **Pay IDs and QR codes.** Customers send and request money with an ID such as `ravi@aroha`, or by scanning a code. The name is shown before anything is paid, and a six-digit PIN approves it.
- **Instant updates.** Money and notifications appear on the other person's open page without a refresh.
- **Other banks and bills.** IMPS, NEFT and RTGS style transfers of up to ₹25,00,000, and bill payments. No real payment network or biller is connected. NEFT settles at end of day, and a payment the other bank cannot place is returned.
- **Loan applications.** Personal, home, vehicle, education and business loans, with an income check before staff see them.
- **Receipts, notifications and search.** Every payment has a reference number, a status and a PDF receipt. Statements can be searched, filtered and saved as PDF or CSV.
- **Risk alerts.** High-value payments, rapid requests, repeated failed sign-ins and new browsers are flagged for review.

| End of day | Loan repayment plan |
|---|---|
| ![Administrator closing the business day with ledger checks](docs/end-of-day.png) | ![Loan with its EMI plan](docs/products.png) |
| **Statement search** | **Receipt** |
| ![Statement filtered by a search](docs/statement.png) | ![Receipt with a reference number and status](docs/receipt.png) |
| **Payments and saved payees** | **Staff approvals** |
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
@("POSTGRES_PASSWORD=$(New-Password)", "AROHA_KEY=$([Convert]::ToBase64String((New-Bytes 32)))") | Set-Content .env -Encoding ascii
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

After that, double-click Start Aroha Ledger.cmd to start everything. If Windows blocks scripts, use the command in step 5 instead.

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
7. Take a loan under Products and approve it as staff. Then sign in as an ADMIN, open End of day and choose Close 30 days. Go back to the customer to see interest, notifications and, once a month has passed, the first EMI.

## Tests

The backend tests cover approvals, holds, limits, reversals, simultaneous requests, EMIs, late fees, scheduled payments, end-of-day processing, interest, account status and sign-in lockout. GitHub runs them and builds the web pages on every push.

With the app running and Edge installed, these check it end to end. Leave a minute between them because sign-in attempts are limited. They add made-up records to the database. verify-online.mjs checks the online version through its HTTPS address.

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

`node verify-phones.mjs` opens two customers on two phone-sized browsers. They pay each other by QR code and money request, and it also checks bank transfers, bills and loans.

## Put it online

[DEPLOY.md](DEPLOY.md) explains how to publish the demo. Online, visitors pick customer, staff or admin with one click, every page says it is a demo, and the sample data resets each day.

## Limits

This is a sandbox, not a bank. Never enter real details. The local version has no HTTPS, so keep it on your own computer. The online version adds HTTPS and shared demo accounts, but it has not had an independent security review and must not hold real money or real customers.

## Technical notes

### Where the banking rules live

| Class | Job |
|---|---|
| Bank | API entry point. Checks the role, blocks repeated requests and runs one change at a time |
| Ledger | Journal entries, balances, holds and the ledger checks |
| EndOfDay, DayClock | Closes business days, by hand or automatically |
| Payments, Limits | New accounts, cash requests, transfers, new products, alerts and fraud limits |
| Loans | EMI plans, collection, late fees and early repayment |
| Products, Interest | Recurring and fixed deposits, maturity and interest |
| Schedules | Payments sent on future dates |
| Reversals | Opposite entries, with a second person deciding |
| Notices | Messages shown to customers |
| Payees | Saved transfer recipients |
| StaffDesk | Account status and approvals |
| BankView | Read-only data for each screen |

### Money and interest

- Amounts are exact decimals in INR. Each journal row has one debit and one credit, and every change happens in one transaction under a shared PostgreSQL lock. That suits one local branch, not high volume.
- Available money is the balance less pending withdrawals and transfers. Every debit is checked against it.
- A day is limited to ₹2,00,000 of transfers and ₹1,00,000 of withdrawals. A new recipient can receive ₹10,000 a day until the business day after they are saved as a payee. Transfers between a customer's own accounts are exempt.
- Loans charge 10% a year over 3, 6 or 12 EMIs, using the standard reducing-balance formula. A missed EMI is tried again every day and gets one ₹100 fee. Repaying early charges interest only for the days used.
- Fixed deposits (6.5%) and recurring deposits (6%) run for 90 days with simple interest on a 365-day year. A product keeps the rate it was opened with, and products opened before interest was added stay at zero.
- Savings earn 3% a year on each day's closing balance, paid at month end. Loans from before EMIs were added are still repaid in one payment. Recurring deposits take equal payments on days 0, 30 and 60, and earn interest from those scheduled dates even if a payment is late.
- Deposits cannot be closed early, and a loan that stays unpaid is not written off.

### The business day

The bank keeps its own business date, shown at the top of each screen. Closing a day accrues savings interest, moves the date forward, pays matured deposits, collects EMIs and installments, sends scheduled payments and then compares the ledger with the product records. Each result is kept in the list of closed days.

If the business date is behind the calendar, the app closes the missing days when it starts and once an hour. Closing days by hand moves the date ahead, and it then stays there until the calendar catches up. Closed days cannot be undone.

### The online version

- It runs from the Dockerfile with the online profile. DemoMode, DemoSignIn, DemoData and DemoClock are only active there, so a local copy has no one-click sign-in and is never reset.
- The reset creates five months of sample banking by running the real end-of-day engine. It refuses any database that already held other data.
- Cookies are sent only over HTTPS. New accounts need the owner code. Visitors share three accounts, cannot change their security settings and pay without an authenticator code.
- Visitors can see text that others type, such as payee names and reversal reasons, until the next reset.

### Sign-in and sessions

- Login IDs have 4 to 40 characters and passwords 15 to 128. Codes use SHA1, six digits and 30 seconds. The previous code is also accepted, for slow typing or small clock drift.
- A password reset needs the recovery key and a fresh code, and signs out every session. Keep .env, because existing logins need its AROHA_KEY.
- Each visitor can make 15 sign-in or payment-code attempts a minute.
- Sessions end after 10 minutes without activity or eight hours in total. Browser names come from the user agent and do not prove which device it is.
- Contact checks accept only @example.test addresses and numbers starting 00000. Codes are written to .tools, and nothing is sent.

### Profile checks

Staff share one queue and can approve a profile or ask for changes. No documents or identity numbers are collected, and an approved profile cannot be edited.

### Storage

Flyway manages the aroha_phase1 schema in PostgreSQL on 127.0.0.1 port 15432.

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

The package command also runs the backend tests listed above. They need the PostgreSQL container and use a separate aroha_test schema, which is emptied on each run, so demo data is not touched. Close the server window before rebuilding, because Windows locks the running JAR.

The project-local Maven distribution is ignored by Git. On another computer use the backend Maven wrapper. Run npm.cmd ci and npm.cmd run build in frontend to reproduce the web build.
