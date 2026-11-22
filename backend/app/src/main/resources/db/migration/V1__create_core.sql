CREATE TABLE organization (
    id uuid PRIMARY KEY,
    name varchar(120) NOT NULL
);

CREATE TABLE organization_member (
    organization_id uuid NOT NULL REFERENCES organization(id),
    username varchar(120) NOT NULL,
    role varchar(32) NOT NULL CHECK (role IN ('ORGANIZATION_ADMIN', 'VIEWER')),
    PRIMARY KEY (organization_id, username)
);
CREATE INDEX organization_member_username_idx ON organization_member(username);

CREATE TABLE organization_configuration (
    organization_id uuid NOT NULL REFERENCES organization(id),
    kind varchar(20) NOT NULL CHECK (kind IN ('agents', 'repositories', 'policies')),
    id uuid NOT NULL,
    name varchar(120) NOT NULL,
    value varchar(500) NOT NULL,
    PRIMARY KEY (organization_id, kind, id),
    UNIQUE (organization_id, kind, name)
);

CREATE TABLE engineering_task (
    organization_id uuid NOT NULL REFERENCES organization(id),
    id uuid NOT NULL,
    issue_key varchar(32) NOT NULL,
    mode varchar(16) NOT NULL CHECK (mode = 'MOCK'),
    status varchar(32) NOT NULL CHECK (status IN ('COMPLETED', 'FAILED', 'BLOCKED')),
    decision varchar(32) NOT NULL,
    diff text,
    fixture_passed boolean,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, id)
);
CREATE INDEX engineering_task_recent_idx ON engineering_task(organization_id, created_at DESC);

