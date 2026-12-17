package com.vyapaarflow.demo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Explicit opt-in configuration for seeding the fictional VyapaarFlow Demo Mart tenant.
 * Disabled by default so production startup never auto-seeds demo records.
 */
@Component
public class DemoDataProperties {

    private final boolean enabled;
    private final boolean exitAfterSeed;
    private final String demoOwnerPassword;

    public DemoDataProperties(
            @Value("${app.demo-data.enabled:false}") boolean enabled,
            @Value("${app.demo-data.exit-after-seed:false}") boolean exitAfterSeed,
            @Value("${DEMO_OWNER_PASSWORD:}") String demoOwnerPassword) {
        this.enabled = enabled;
        this.exitAfterSeed = exitAfterSeed;
        this.demoOwnerPassword = demoOwnerPassword != null ? demoOwnerPassword : "";
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isExitAfterSeed() {
        return exitAfterSeed;
    }

    public String getDemoOwnerPassword() {
        return demoOwnerPassword;
    }
}
