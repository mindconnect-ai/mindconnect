package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.assets.SuiAssetRegistry;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.vertx.ext.web.Router;

/**
 * The asset registry's two addresses, which the SPA bootstrap imports to install every Semantic UI
 * extension on the class path: the list as JSON and the module that loads them. Both are fixed
 * once the application runs, so they are written once.
 */
final class SuiAssetRoutes {

    private final String list;
    private final String module;

    SuiAssetRoutes(SuiAssetRegistry assetRegistry, ObjectMapper mapper) {
        try {
            this.list = mapper.writeValueAsString(assetRegistry.describe(""));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("The asset registry cannot be written as JSON", e);
        }
        this.module = assetRegistry.moduleScript("");
    }

    void mountOn(Router http) {
        http.get("/sui/assets").handler(context ->
                context.response().putHeader("Content-Type", "application/json").end(list));
        http.get("/sui/assets.js").handler(context ->
                context.response().putHeader("Content-Type", "text/javascript; charset=utf-8").end(module));
    }
}
