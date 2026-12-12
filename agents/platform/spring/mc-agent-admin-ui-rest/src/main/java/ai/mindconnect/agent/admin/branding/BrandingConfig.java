package ai.mindconnect.agent.admin.branding;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Admin UI branding: reads how this installation names and dresses itself from
 * mindconnect.branding.*.
 */
@Configuration(proxyBeanMethods = false)
public class BrandingConfig {

    @Bean
    @ConfigurationProperties(prefix = "mindconnect.branding")
    BrandingProperties brandingProperties() {
        return new BrandingProperties();
    }
}
