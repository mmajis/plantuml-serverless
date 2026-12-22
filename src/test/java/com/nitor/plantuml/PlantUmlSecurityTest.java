package com.nitor.plantuml;

import net.sourceforge.plantuml.security.SecurityProfile;
import net.sourceforge.plantuml.security.SecurityUtils;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class PlantUmlSecurityTest {

    @Test
    void plantUmlRunsInSandboxOnceAnyHandlerCodeHasLoaded() {
        new PlantUmlUtil();

        assertEquals(SecurityProfile.SANDBOX, SecurityUtils.getSecurityProfile());
        assertEquals("SANDBOX", System.getProperty(PlantUmlSecurity.PROFILE_PROPERTY));
    }

    @Test
    void enforceSandboxIsIdempotent() {
        PlantUmlSecurity.enforceSandbox();
        PlantUmlSecurity.enforceSandbox();

        assertSame(SecurityProfile.SANDBOX, SecurityUtils.getSecurityProfile());
    }
}
