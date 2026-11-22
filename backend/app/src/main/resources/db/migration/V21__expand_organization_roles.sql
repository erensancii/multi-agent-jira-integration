ALTER TABLE organization_member
    DROP CONSTRAINT organization_member_role_check,
    ADD CONSTRAINT organization_member_role_check CHECK (
        role IN ('ORGANIZATION_ADMIN', 'ENGINEERING_MANAGER', 'DEVELOPER', 'SECURITY_REVIEWER', 'VIEWER')
    );
