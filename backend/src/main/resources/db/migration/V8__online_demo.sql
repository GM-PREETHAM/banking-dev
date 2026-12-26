-- Marks a database that belongs to the online demo. Only a marked or empty database can ever be reset.
CREATE TABLE demo_reset(one boolean PRIMARY KEY DEFAULT true CHECK(one), done timestamptz NOT NULL DEFAULT now());
