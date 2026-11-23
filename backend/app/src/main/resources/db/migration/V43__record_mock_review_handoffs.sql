CREATE TABLE task_execution_review (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    execution_id uuid NOT NULL,
    stage varchar(24) NOT NULL CHECK (stage IN ('QA', 'CODE_REVIEW', 'SECURITY')),
    sequence smallint NOT NULL CHECK ((stage, sequence) IN (('QA', 1), ('CODE_REVIEW', 2), ('SECURITY', 3))),
    agent_id uuid NOT NULL,
    agent_name varchar(120) NOT NULL,
    passed boolean NOT NULL,
    PRIMARY KEY (organization_id, task_id, execution_id, sequence),
    FOREIGN KEY (organization_id, task_id, execution_id) REFERENCES task_execution (organization_id, task_id, id)
);
