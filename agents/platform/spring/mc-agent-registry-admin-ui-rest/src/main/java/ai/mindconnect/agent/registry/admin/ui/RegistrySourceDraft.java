package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.domain.RegistrySourceId;

import java.util.Map;

/**
 * Registry admin UI: the add/edit registry form's fields as text, and their one conversion to a
 * registry source.
 */
record RegistrySourceDraft(
        String id,
        String name,
        String repository,
        String ref,
        String indexPath,
        String tokenEnvVar,
        String baseUrl,
        boolean enabled
) {

    static RegistrySourceDraft empty() {
        return new RegistrySourceDraft(null, null, null, null, null, null, null, true);
    }

    static RegistrySourceDraft of(RegistrySource source) {
        return new RegistrySourceDraft(source.id().value(), source.name(),
                source.owner() + "/" + source.repo(), source.ref(), source.indexPath(),
                source.tokenEnvVar(), source.baseUrl(), source.enabled());
    }

    static RegistrySourceDraft fromForm(Map<String, Object> body) {
        return new RegistrySourceDraft(
                text(body.get("id")), text(body.get("name")), text(body.get("repository")),
                text(body.get("ref")), text(body.get("indexPath")), text(body.get("tokenEnvVar")),
                text(body.get("baseUrl")), bool(body.get("enabled")));
    }

    RegistrySource toSource(RegistrySource existing) {
        RegistrySource parsed = RegistrySource.of(repository);
        RegistrySourceId sourceId = existing != null ? existing.id()
                : id != null && !id.isBlank() ? RegistrySourceId.of(id) : parsed.id();
        String effectiveRef = ref != null && !ref.isBlank() ? ref : parsed.ref();
        return new RegistrySource(sourceId, name, parsed.owner(), parsed.repo(), effectiveRef,
                indexPath, tokenEnvVar, baseUrl, enabled,
                existing != null ? existing.version() : null);
    }

    private static String text(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString().strip();
    }

    private static boolean bool(Object value) {
        if (value == null) return true;
        if (value instanceof Boolean flag) return flag;
        return !"false".equalsIgnoreCase(value.toString());
    }
}
