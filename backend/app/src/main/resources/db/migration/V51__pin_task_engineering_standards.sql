CREATE TABLE task_engineering_standard (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    standard_id uuid NOT NULL,
    version integer NOT NULL,
    PRIMARY KEY (organization_id, task_id, standard_id),
    FOREIGN KEY (organization_id, task_id) REFERENCES engineering_task (organization_id, id),
    FOREIGN KEY (organization_id, standard_id, version)
        REFERENCES engineering_standard_revision (organization_id, standard_id, version)
);
