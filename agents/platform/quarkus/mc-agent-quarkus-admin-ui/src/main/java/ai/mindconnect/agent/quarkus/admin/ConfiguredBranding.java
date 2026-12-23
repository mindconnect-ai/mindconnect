package ai.mindconnect.agent.quarkus.admin;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import org.eclipse.microprofile.config.Config;

import java.util.function.Consumer;

/**
 * The installation's one brand, read from {@code mindconnect.branding.*}. The variants a host name
 * switches to ({@code mindconnect.branding.switch.*}) are not read here.
 */
record ConfiguredBranding(Config config) {

    private static final String PREFIX = "mindconnect.branding.";

    BrandingProperties properties() {
        var branding = new BrandingProperties();
        set("title", branding::setTitle);
        set("document-title", branding::setDocumentTitle);
        set("logo", branding::setLogo);
        set("logo-href", branding::setLogoHref);
        set("favicon", branding::setFavicon);
        set("theme", branding::setTheme);
        set("stylesheet", branding::setStylesheet);
        set("assets-dir", branding::setAssetsDir);
        return branding;
    }

    private void set(String name, Consumer<String> setter) {
        config.getOptionalValue(PREFIX + name, String.class).ifPresent(setter);
    }
}
