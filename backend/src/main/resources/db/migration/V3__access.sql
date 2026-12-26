ALTER TABLE identity_login DROP CONSTRAINT identity_login_role_check;
ALTER TABLE identity_login ADD CONSTRAINT valid_role CHECK(role IN ('CUSTOMER','STAFF','ADMIN','SECURITY'));
ALTER TABLE identity_login ADD COLUMN recovery_digest bytea;
ALTER TABLE identity_login ADD COLUMN email_demo text;
ALTER TABLE identity_login ADD COLUMN mobile_demo text;
CREATE TABLE access_invite (
 digest bytea PRIMARY KEY, role text NOT NULL CHECK(role IN ('STAFF','ADMIN','SECURITY')),
 expires_at timestamptz NOT NULL DEFAULT now()+interval '15 minutes'
);
CREATE TABLE device_session (
 id uuid PRIMARY KEY, owner_id uuid NOT NULL REFERENCES identity_login(customer_id),
 label text NOT NULL, started timestamptz NOT NULL DEFAULT now(),
 seen timestamptz NOT NULL DEFAULT now(), revoked boolean NOT NULL DEFAULT false
);
CREATE INDEX device_owner ON device_session(owner_id);
CREATE TABLE risk_alert (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 owner_id uuid NOT NULL REFERENCES identity_login(customer_id),
 reason text NOT NULL, opened timestamptz NOT NULL DEFAULT now(),
 reviewed_by uuid REFERENCES identity_login(customer_id), reviewed_at timestamptz
);
