CREATE TABLE identity_login (
  customer_id uuid PRIMARY KEY REFERENCES customer,
  login varchar(40) UNIQUE NOT NULL,
  password_hash text NOT NULL,
  otp_secret bytea NOT NULL,
  last_step bigint NOT NULL,
  role text NOT NULL DEFAULT 'CUSTOMER' CHECK(role='CUSTOMER')
);
CREATE TABLE login_event (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  customer_id uuid REFERENCES customer,
  action text NOT NULL,
  occurred_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX login_event_owner ON login_event(customer_id,occurred_at DESC);
