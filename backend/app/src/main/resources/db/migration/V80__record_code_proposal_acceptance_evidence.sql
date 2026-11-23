CREATE TABLE code_proposal_acceptance_evidence (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    snapshot_id uuid NOT NULL,
    proposal_id uuid NOT NULL,
    criterion_number integer NOT NULL CHECK (criterion_number > 0),
    result text NOT NULL CHECK (result IN ('PASS', 'FAIL', 'NOT_VERIFIED')),
    evidence text NOT NULL CHECK (char_length(evidence) BETWEEN 1 AND 1000),
    reviewed_by varchar(120) NOT NULL,
    reviewed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, task_id, snapshot_id, proposal_id, criterion_number),
    FOREIGN KEY (organization_id, task_id, snapshot_id, proposal_id)
        REFERENCES task_code_proposal (organization_id, task_id, snapshot_id, id)
);
