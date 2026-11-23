ALTER TABLE engineering_standard_revision
    ADD COLUMN repository_id uuid,
    ADD COLUMN repository_name varchar(120),
    ADD CHECK ((repository_id IS NULL) = (repository_name IS NULL));
