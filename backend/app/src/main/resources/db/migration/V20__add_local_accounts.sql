CREATE TABLE local_account (
    username varchar(64) PRIMARY KEY CHECK (username ~ '^[a-z0-9][a-z0-9._-]{2,63}$' AND username <> 'operator'),
    password_hash varchar(200) NOT NULL CHECK (password_hash LIKE '{bcrypt}%'),
    created_at timestamptz NOT NULL DEFAULT now()
);
