INSERT INTO branch(code,name) VALUES ('BLR01','Bengaluru Central');
CREATE SEQUENCE demo_number START 410000000001;
ALTER TABLE account ADD COLUMN kind text NOT NULL DEFAULT 'Savings' CHECK(kind IN ('Savings','Current'));
CREATE UNIQUE INDEX live_kind ON account(customer_id,kind) WHERE status<>'closed';
CREATE TABLE instruction(
 id uuid PRIMARY KEY, owner uuid NOT NULL REFERENCES customer,
 operation text NOT NULL, source text NOT NULL REFERENCES account(account_number),
 target text, amount numeric(16,2) NOT NULL CHECK(amount>0),
 state text NOT NULL CHECK(state IN ('pending','approved','declined','settled')),
 reviewer uuid REFERENCES customer, created timestamptz NOT NULL DEFAULT now(),
 due date, paid int NOT NULL DEFAULT 0, CHECK(owner IS DISTINCT FROM reviewer)
);
CREATE TABLE journal(
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, ref uuid NOT NULL REFERENCES instruction,
 posted timestamptz NOT NULL DEFAULT now(), memo text NOT NULL,
 debit text NOT NULL, credit text NOT NULL, amount numeric(16,2) NOT NULL CHECK(amount>0),
 CHECK(debit<>credit)
);
CREATE INDEX deb ON journal(debit);
CREATE INDEX cred ON journal(credit);
CREATE VIEW posting AS
 SELECT id,ref,posted,memo,debit AS ledger,credit AS other,-amount AS delta FROM journal
 UNION ALL SELECT id,ref,posted,memo,credit,debit,amount FROM journal;
CREATE FUNCTION protect_journal() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Journal is append-only'; END $$;
CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON journal FOR EACH ROW EXECUTE FUNCTION protect_journal();
CREATE TABLE bank_command(id uuid PRIMARY KEY, actor uuid NOT NULL REFERENCES customer, action text NOT NULL, created timestamptz DEFAULT now());
