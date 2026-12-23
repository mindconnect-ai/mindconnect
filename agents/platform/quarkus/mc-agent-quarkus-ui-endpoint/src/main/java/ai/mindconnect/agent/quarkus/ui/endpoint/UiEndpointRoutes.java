package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.assets.SuiAssetRegistry;
import ai.mindconnect.ui.endpoint.UiAppShell;
import ai.mindconnect.ui.endpoint.UiRouter;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.arc.All;
import io.quarkus.runtime.configuration.MemorySize;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;

/**
 * Builds the application's one {@link UiRouter} from its beans and mounts it while Quarkus sets up
 * its HTTP router, so the routes are there before the server takes a request.
 */
@Singleton
public class UiEndpointRoutes {

    /** The most a call may send; below Quarkus' own {@code quarkus.http.limits.max-body-size}, which answers without a screen. */
    static final String MAX_REQUEST_SIZE = "mindconnect.upload.max-request-size";

    private final List<UiRouterCustomizer> routerCustomizers;
    private final List<VertxUiRequestCustomizer> requestCustomizers;
    private final List<VertxUiInterceptor> interceptors;
    private final Instance<UiAppShell> shell;
    private final ObjectMapper mapper;
    private final MemorySize maxRequestSize;

    UiEndpointRoutes(@All List<UiRouterCustomizer> routerCustomizers,
                     @All List<VertxUiRequestCustomizer> requestCustomizers,
                     @All List<VertxUiInterceptor> interceptors, Instance<UiAppShell> shell, ObjectMapper mapper,
                     @ConfigProperty(name = MAX_REQUEST_SIZE, defaultValue = "100M") MemorySize maxRequestSize) {
        this.routerCustomizers = routerCustomizers;
        this.requestCustomizers = requestCustomizers;
        this.interceptors = interceptors;
        this.shell = shell;
        this.mapper = mapper;
        this.maxRequestSize = maxRequestSize;
    }

    void mount(@Observes Router http, Vertx vertx) {
        var router = new UiRouter();
        if (shell.isResolvable()) router.shell(shell.get());
        routerCustomizers.forEach(customizer -> customizer.customize(router));
        new SuiAssetRoutes(SuiAssetRegistry.fromClasspath(), mapper).mountOn(http);
        try {
            new UiRouterVertxAdapter(router, mapper, requestCustomizers, interceptors, maxRequestSize.asLongValue(),
                    Files.createTempDirectory("mindconnect-uploads")).mountOn(vertx, http);
        } catch (IOException e) {
            throw new UncheckedIOException("No directory for uploads", e);
        }
    }
}
