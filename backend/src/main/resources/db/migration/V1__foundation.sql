CREATE TABLE currency (
  code varchar(3) PRIMARY KEY CHECK (code ~ '^[A-Z]{3}$'),
  decimals smallint NOT NULL CHECK (decimals BETWEEN 0 AND 4)
);
INSERT INTO currency VALUES ('INR',2);
CREATE TABLE branch (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  code text UNIQUE NOT NULL, name text NOT NULL
);
CREATE TABLE customer (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  display_name text NOT NULL,
  kyc_status text NOT NULL DEFAULT 'pending' CHECK (kyc_status IN ('pending','verified','rejected')),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE staff (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  branch_id uuid NOT NULL REFERENCES branch,
  display_name text NOT NULL
);
CREATE TABLE account (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  branch_id uuid NOT NULL REFERENCES branch,
  customer_id uuid NOT NULL REFERENCES customer,
  account_number text UNIQUE NOT NULL,
  currency_code varchar(3) NOT NULL DEFAULT 'INR' REFERENCES currency,
  status text NOT NULL DEFAULT 'pending' CHECK(status IN ('pending','active','frozen','closed')),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX account_customer_idx ON account(customer_id);
CREATE INDEX account_branch_idx ON account(branch_id);
CREATE INDEX staff_branch_idx ON staff(branch_id);
