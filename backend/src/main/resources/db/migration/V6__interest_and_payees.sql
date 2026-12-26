-- Products opened before this version keep their original zero-interest terms.
ALTER TABLE instruction ADD COLUMN rate numeric(5,2) NOT NULL DEFAULT 0 CHECK(rate BETWEEN 0 AND 100);
CREATE TABLE payee(
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 owner uuid NOT NULL REFERENCES customer,
 nickname varchar(40) NOT NULL,
 account_number text NOT NULL REFERENCES account(account_number),
 created timestamptz NOT NULL DEFAULT now(),
 UNIQUE(owner,account_number)
);
