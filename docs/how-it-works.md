# How it works

A short tour of Aroha Ledger: how a payment moves from a click to the ledger, and what keeps the books correct.

[Try the live demo](https://aroha-ledger.onrender.com) · [Back to the README](../README.md)

## The big picture

```mermaid
flowchart TB
  B["Browser<br/>React and TypeScript"] -->|"HTTPS, session cookie, CSRF token"| S["Sign-in and roles<br/>Identity, Security, Limiter"]
  S --> A["Bank<br/>checks the role, takes the lock, blocks repeats"]
  A --> C["Customer rules<br/>Payments, Limits, Products, Loans"]
  A --> T["Staff rules<br/>StaffDesk, Reversals"]
  A --> E["End of day<br/>EndOfDay, Schedules, Interest"]
  C --> L["Ledger<br/>the only class that posts entries"]
  T --> L
  E --> L
  L --> P[("PostgreSQL<br/>append-only journal")]
```

Every change goes through one entry point, `Bank`, and every movement of money goes through `Ledger`. Online, the app runs on Render and the database on Neon.

## One payment, step by step

Ravi is a saved payee, and a customer sends him ₹60,000. Transfers of ₹50,000 or more to someone else need a second person.

```mermaid
sequenceDiagram
  actor Customer
  participant Bank
  participant Ledger
  actor Staff
  Customer->>Bank: Send ₹60,000 with a request ID and a fresh code
  Bank->>Bank: Check role, code, available money and daily limits
  Bank->>Ledger: Save the request as pending
  Note over Ledger: ₹60,000 is on hold. The balance is unchanged,<br/>but the money cannot be spent again.
  Bank-->>Customer: Waiting for approval
  Staff->>Bank: Approve
  Bank->>Ledger: Check the money again and post one entry
  Note over Ledger: The sender goes down and the receiver goes up<br/>in the same row.
  Bank-->>Customer: Notification and receipt
```

A smaller transfer skips the wait and is posted straight away. If staff decline, the hold ends and nothing is posted.

In the online demo, visitors share accounts and have no authenticator, so the code step is skipped there.

## The ledger

Each journal row names two ledgers and one amount. `debit` is the ledger the money leaves and `credit` is the one it reaches, so a row always balances.

| What happened | Debit | Credit | Amount |
|---|---|---|---|
| A ₹1,000 deposit is approved | Cash | Customer | 1,000 |
| The customer sends ₹250 to Ravi | Customer | Ravi | 250 |
| Savings interest is paid | Interest expense | Customer | 2.50 |
| The ₹250 transfer is reversed | Ravi | Customer | 250 |

No balance is stored anywhere. A balance is the sum of an account's entries, so it cannot drift away from its history. A database trigger refuses to edit or delete a journal row, which is why a mistake is fixed with an opposite entry.

## The life of a request

```mermaid
stateDiagram-v2
  [*] --> pending: needs a second person
  [*] --> approved: allowed straight away
  pending --> approved: staff approve
  pending --> declined: staff decline
  approved --> reversed: staff ask and an administrator agrees
  approved --> settled: loan repaid or deposit paid out
```

## Closing the day

The bank keeps its own date. Closing a day does these steps in one transaction:

1. Work out the day's savings interest, and pay it at month end.
2. Move the business date forward.
3. Pay out matured deposits.
4. Collect loan EMIs, charging a late fee for a missed one, and recurring deposit installments.
5. Send scheduled payments.
6. Compare the ledger with the loan and deposit records, and save whether they agree.

## What could go wrong, and what stops it

| Problem | What stops it |
|---|---|
| A double click sends a payment twice | Each request has an ID that is accepted only once |
| Two requests spend the same money | Changes take turns behind one database lock, and pending withdrawals and transfers are held |
| Someone approves their own request | The database rejects a reviewer who is also the owner or the person who asked |
| The app stops halfway through | The whole change is one transaction, so it all happens or none of it does |
| Someone rewrites history | The journal refuses edits and deletes |
| A stolen password is used | Payments also need a one-time code, large ones need staff, and new recipients have a low limit |

## Choices and trade-offs

- **One lock for the whole bank.** It is simple and easy to prove correct, but payments cannot run side by side. A busier bank would lock single accounts.
- **Balances added up each time.** They are always right, but get slower as the journal grows. A real bank would keep checked daily totals.
- **Sessions in memory.** This is fine for one server. Several servers would need shared sessions, and a restart signs everyone out.
- **The daily demo reset clears the journal.** Only the online demo does this. The trigger stops edits and deletes, but not someone with full control of the database.

## What broke in production

The app passed its tests but failed on its first real start at Neon with `function bank_date() does not exist`. The tables were there, but Neon ignored the schema name sent in the connection address, so the app was looking in the wrong place. A standard PostgreSQL server accepts that setting, which is why the tests had not caught it.

The failure was reproduced on a test database that forgets the setting in the same way. The fix sets the schema on every new connection, and it worked on that same database before it was deployed.
