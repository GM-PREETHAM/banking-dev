-- Pay IDs, payment PINs, and private accounts for visitors. A visitor's customer, staff and admin sign-ins share one tenant.
ALTER TABLE customer
 ADD COLUMN pay_id text UNIQUE CHECK(pay_id ~ '^[a-z0-9][a-z0-9.]{2,29}$'),
 ADD COLUMN pin_hash bytea,
 ADD COLUMN pin_wrong smallint NOT NULL DEFAULT 0,
 ADD COLUMN pin_retry timestamptz,
 ADD COLUMN tenant uuid REFERENCES customer;

ALTER TABLE instruction
 ADD COLUMN channel text,
 ADD COLUMN note varchar(80),
 DROP CONSTRAINT instruction_state_check,
 ADD CONSTRAINT instruction_state_check CHECK(state IN ('pending','approved','declined','settled','reversed','returned'));

CREATE TABLE money_request(
 id uuid PRIMARY KEY, requester uuid NOT NULL REFERENCES customer, payer uuid NOT NULL REFERENCES customer,
 account_number text NOT NULL REFERENCES account(account_number), amount numeric(16,2) NOT NULL CHECK(amount>0),
 note varchar(80), day date NOT NULL DEFAULT bank_date(), created timestamptz NOT NULL DEFAULT now(),
 state text NOT NULL DEFAULT 'open' CHECK(state IN ('open','paid','declined','cancelled')),
 payment uuid REFERENCES instruction, CHECK(requester<>payer)
);
CREATE INDEX money_request_people ON money_request(payer,requester) WHERE state='open';

-- Accounts at other banks.
CREATE TABLE beneficiary(
 id uuid PRIMARY KEY, owner uuid NOT NULL REFERENCES customer, name varchar(40) NOT NULL,
 ifsc varchar(11) NOT NULL CHECK(ifsc ~ '^[A-Z]{4}0[A-Z0-9]{6}$'), number varchar(18) NOT NULL CHECK(number ~ '^[0-9]{9,18}$'),
 added date NOT NULL DEFAULT bank_date(), UNIQUE(owner,ifsc,number)
);

CREATE TABLE loan_application(
 loan uuid PRIMARY KEY REFERENCES instruction, kind text NOT NULL, purpose varchar(100) NOT NULL, employment text NOT NULL,
 income numeric(16,2) NOT NULL CHECK(income>0), obligations numeric(16,2) NOT NULL CHECK(obligations>=0),
 emi numeric(16,2) NOT NULL, share numeric(5,1) NOT NULL
);
