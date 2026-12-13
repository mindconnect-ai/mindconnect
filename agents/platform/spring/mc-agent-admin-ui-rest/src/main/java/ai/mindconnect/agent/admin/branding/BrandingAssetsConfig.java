package ai.mindconnect.agent.admin.branding;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Admin UI branding: serves mindconnect.branding.assets-dir at /branding/** so a logo and
 * stylesheet can sit next to a deployed app.
 */
@Configuration
@Slf4j
public class BrandingAssetsConfig implements WebMvcConfigurer {

    private final BrandingProperties branding;

    public BrandingAssetsConfig(BrandingProperties branding) {
        this.branding = branding;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String configured = branding.getAssetsDir();
        if (configured == null) {
            return;
        }
        Path dir = Path.of(configured).toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            log.warn("mindconnect.branding.assets-dir is {}, which is not a directory — {}/** serves nothing yet",
                    dir, BrandingProperties.ASSETS_PATH);
        }
        String location = dir.toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler(BrandingProperties.ASSETS_PATH + "/**").addResourceLocations(location);
        log.info("Branding assets: {}/** -> {}", BrandingProperties.ASSETS_PATH, dir);
    }
}
