ALTER TABLE organization_configuration ADD COLUMN policy_version integer;

CREATE TABLE policy_revision (
    organization_id uuid NOT NULL REFERENCES organization(id),
    policy_id uuid NOT NULL,
    version integer NOT NULL CHECK (version > 0),
    action varchar(120) NOT NULL,
    decision varchar(32) NOT NULL CHECK (decision IN ('ALLOW', 'DENY', 'REQUIRE_APPROVAL')),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, policy_id, version)
);

INSERT INTO policy_revision (organization_id, policy_id, version, action, decision)
SELECT organization_id, id, 1, name, value FROM organization_configuration WHERE kind = 'policies';
UPDATE organization_configuration SET policy_version = 1 WHERE kind = 'policies';

CREATE FUNCTION record_policy_revision() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'UPDATE' THEN
        IF (NEW.name, NEW.value) IS NOT DISTINCT FROM (OLD.name, OLD.value) THEN
            RETURN NEW;
        END IF;
        NEW.policy_version := OLD.policy_version + 1;
    ELSE
        NEW.policy_version := 1;
    END IF;
    INSERT INTO policy_revision (organization_id, policy_id, version, action, decision)
    VALUES (NEW.organization_id, NEW.id, NEW.policy_version, NEW.name, NEW.value);
    RETURN NEW;
END;
$$;

CREATE TRIGGER organization_configuration_policy_revision
BEFORE INSERT OR UPDATE OF name, value ON organization_configuration
FOR EACH ROW WHEN (NEW.kind = 'policies') EXECUTE FUNCTION record_policy_revision();

ALTER TABLE organization_configuration ADD CONSTRAINT organization_configuration_policy_version CHECK (
    (kind = 'policies' AND policy_version IS NOT NULL AND policy_version > 0)
    OR (kind <> 'policies' AND policy_version IS NULL)
);

ALTER TABLE engineering_task
    ADD COLUMN evaluated_policy_id uuid,
    ADD COLUMN evaluated_policy_version integer,
    ADD CONSTRAINT engineering_task_policy_snapshot FOREIGN KEY
        (organization_id, evaluated_policy_id, evaluated_policy_version)
        REFERENCES policy_revision (organization_id, policy_id, version),
    ADD CONSTRAINT engineering_task_policy_snapshot_pair
        CHECK ((evaluated_policy_id IS NULL) = (evaluated_policy_version IS NULL));
