package ai.mindconnect.agent.admin.branding;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Reads how this installation names and dresses itself from {@code mindconnect.branding.*}. */
@Configuration(proxyBeanMethods = false)
public class BrandingConfig {

    @Bean
    @ConfigurationProperties(prefix = "mindconnect.branding")
    BrandingProperties brandingProperties() {
        return new BrandingProperties();
    }
}
