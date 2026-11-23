CREATE TABLE engineering_standard_revision (
    organization_id uuid NOT NULL REFERENCES organization(id),
    standard_id uuid NOT NULL,
    version integer NOT NULL CHECK (version > 0),
    title varchar(120) NOT NULL CHECK (btrim(title) <> ''),
    guidance varchar(8000) NOT NULL CHECK (btrim(guidance) <> ''),
    approved_by varchar(120) NOT NULL,
    approved_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, standard_id, version)
);
