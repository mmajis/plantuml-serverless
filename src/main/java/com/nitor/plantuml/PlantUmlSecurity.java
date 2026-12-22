package com.nitor.plantuml;

import net.sourceforge.plantuml.security.SecurityProfile;
import net.sourceforge.plantuml.security.SecurityUtils;

/**
 * Runs PlantUML in its SANDBOX security profile: diagrams cannot read files, environment variables
 * or system properties, and cannot fetch URLs. Bundled resources (the standard library and themes)
 * still work.
 *
 * <p>PlantUML reads the profile once, the first time it needs it, so this has to run before any
 * other PlantUML code. {@link PlantUmlUtil} calls it from its static initializer. If PlantUML ends
 * up with any other profile, class initialization fails, so the function cannot start without the
 * sandbox (fail closed).
 */
public final class PlantUmlSecurity {

  static final String PROFILE_PROPERTY = "PLANTUML_SECURITY_PROFILE";
  static final SecurityProfile REQUIRED_PROFILE = SecurityProfile.SANDBOX;

  private PlantUmlSecurity() {
  }

  public static synchronized void enforceSandbox() {
    System.setProperty(PROFILE_PROPERTY, REQUIRED_PROFILE.name());
    SecurityProfile active = SecurityUtils.getSecurityProfile();
    if (active != REQUIRED_PROFILE) {
      throw new IllegalStateException("PlantUML security profile is " + active + ", expected "
          + REQUIRED_PROFILE + ". Refusing to render diagrams outside the sandbox.");
    }
  }
}
