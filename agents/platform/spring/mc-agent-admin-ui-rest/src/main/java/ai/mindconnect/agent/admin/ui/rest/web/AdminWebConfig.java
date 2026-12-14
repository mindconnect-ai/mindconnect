package ai.mindconnect.agent.admin.ui.rest.web;

import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import lombok.extern.slf4j.Slf4j;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.api.service.connection.UserSetupService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.extension.port.in.ExtensionService;

/**
 * Admin UI web layer: puts the extension route guard, the namespace access guard and the user setup checks in
 * front of the requests this app handles, in that order, and serves mindconnect.branding.assets-dir at
 * /branding/** so a logo and stylesheet can sit next to a deployed app.
 */
@Configuration(proxyBeanMethods = false)
@Slf4j
public class AdminWebConfig implements WebMvcConfigurer {

    private final ManagementRuntime runtime;
    private final UserSetupService userSetupService;
    private final BrandingProperties branding;

    public AdminWebConfig(ManagementRuntime runtime, UserSetupService userSetupService, BrandingProperties branding) {
        this.runtime = runtime;
        this.userSetupService = userSetupService;
        this.branding = branding;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new ExtensionRouteInterceptor(extensionService()));
        registry.addInterceptor(new NamespaceAccessInterceptor(runtime.namespaceService(),
                runtime.get(ScopeSupplier.class), this::opensToUsers));
        registry.addInterceptor(new UserSetupInterceptor(userSetupService));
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

    private boolean opensToUsers(String path) {
        try {
            return extensionService().opensToUsers(path);
        } catch (IllegalStateException noScope) {
            return false;
        }
    }

    private ExtensionService extensionService() {
        return runtime.get(ExtensionService.class);
    }
}
