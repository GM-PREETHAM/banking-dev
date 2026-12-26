CREATE TABLE kyc_case (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 customer_id uuid NOT NULL REFERENCES customer,
 full_name text NOT NULL, birth_date date NOT NULL, address text NOT NULL,
 pin text NOT NULL, evidence text NOT NULL,
 submitted timestamptz NOT NULL DEFAULT now(),
 state text NOT NULL DEFAULT 'pending' CHECK(state IN ('pending','verified','rejected')),
 reviewer uuid REFERENCES identity_login(customer_id), reviewed timestamptz, note text,
 CHECK(reviewer IS DISTINCT FROM customer_id)
);
CREATE UNIQUE INDEX one_open_case ON kyc_case(customer_id) WHERE state='pending';
CREATE INDEX case_history ON kyc_case(customer_id,submitted DESC);
