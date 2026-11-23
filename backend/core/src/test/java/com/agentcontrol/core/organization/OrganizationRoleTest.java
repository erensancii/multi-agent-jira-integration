package com.agentcontrol.core.organization;


import org.junit.jupiter.api.Test;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.*;
import static org.junit.jupiter.api.Assertions.*;

class OrganizationRoleTest {
    @Test
    void separatesPreparationReviewAndRemotePublication() {
        assertTrue(OrganizationRole.DEVELOPER.permits(PROPOSE));
        assertFalse(OrganizationRole.DEVELOPER.permits(REVIEW));
        assertFalse(OrganizationRole.DEVELOPER.permits(PUBLISH));

        assertTrue(OrganizationRole.SECURITY_REVIEWER.permits(REVIEW));
        assertFalse(OrganizationRole.SECURITY_REVIEWER.permits(PROPOSE));
        assertFalse(OrganizationRole.SECURITY_REVIEWER.permits(PUBLISH));

        assertTrue(OrganizationRole.ENGINEERING_MANAGER.permits(DISPATCH));
        assertTrue(OrganizationRole.ENGINEERING_MANAGER.permits(PUBLISH));
        assertFalse(OrganizationRole.ENGINEERING_MANAGER.permits(ADMINISTER));
        assertTrue(OrganizationRole.ORGANIZATION_ADMIN.permits(ADMINISTER));
        assertFalse(OrganizationRole.VIEWER.permits(SOURCE_READ));
    }
}
