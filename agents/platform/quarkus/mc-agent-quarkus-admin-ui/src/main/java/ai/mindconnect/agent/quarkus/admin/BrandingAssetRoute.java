package ai.mindconnect.agent.quarkus.admin;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.FileSystemAccess;
import io.vertx.ext.web.handler.StaticHandler;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/** Serves a brand's own logo and stylesheets from the directory the installation keeps them in. */
@Singleton
public class BrandingAssetRoute {

    private static final Logger log = LoggerFactory.getLogger(BrandingAssetRoute.class);

    private final BrandingProperties branding;

    BrandingAssetRoute(BrandingProperties branding) {
        this.branding = branding;
    }

    void mount(@Observes Router http) {
        String configured = branding.getAssetsDir();
        if (configured == null) return;
        Path dir = Path.of(configured).toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            log.warn("mindconnect.branding.assets-dir is {}, which is not a directory — {}/** serves nothing yet",
                    dir, BrandingProperties.ASSETS_PATH);
        }
        http.route(BrandingProperties.ASSETS_PATH + "/*").handler(StaticHandler.create(FileSystemAccess.ROOT, dir.toString()));
        log.info("Branding assets: {}/** -> {}", BrandingProperties.ASSETS_PATH, dir);
    }
}
