package ai.mindconnect.agent.admin.branding;

import ai.mindconnect.ui.assets.SuiAssetRegistry;
import ai.mindconnect.ui.endpoint.UiAppShell;
import ai.mindconnect.ui.endpoint.UiResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Admin UI branding: reads how this installation names and dresses itself from
 * mindconnect.branding.*, and answers a browser that loads a screen with the SPA shell in the
 * branding of the host it asked under.
 */
@Configuration(proxyBeanMethods = false)
public class BrandingConfig {

    @Bean
    @ConfigurationProperties(prefix = "mindconnect.branding")
    BrandingProperties brandingProperties() {
        return new BrandingProperties();
    }

    @Bean
    BrandedDocuments brandedDocuments(BrandingProperties branding, ObjectProvider<SuiAssetRegistry> assets) {
        return new BrandedDocuments(branding, assets.getIfAvailable());
    }

    @Bean
    UiAppShell spaShell(BrandedDocuments shell) {
        return (request, page) -> UiResponse.html(shell.index(request.host()));
    }
}
