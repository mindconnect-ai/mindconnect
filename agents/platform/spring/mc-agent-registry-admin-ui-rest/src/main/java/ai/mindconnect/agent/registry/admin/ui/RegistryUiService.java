package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.domain.RegistrySourceId;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.model.UiPage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Optional;

/** Registry admin UI: the endpoints that list, add, change and remove registries. */
@UiEndpoint(name = "Registry", value = RegistryListPage.BASE)
public class RegistryUiService {

    private static final Logger log = LoggerFactory.getLogger(RegistryUiService.class);

    private final RegistryService registry;

    public RegistryUiService(RegistryService registry) {
        this.registry = registry;
    }

    @UiGet
    public UiPage page() {
        return list();
    }

    @UiGet("/api")
    public UiPage list() {
        return new RegistryListPage(registry.sources()).render();
    }

    @UiGet("/api/new")
    public UiPage newSource() {
        return new RegistrySourceFormPage(RegistrySourceDraft.empty(), true, null).render();
    }

    @UiGet("/new")
    public UiPage newSourceScreen() {
        return newSource();
    }

    @UiGet("/api/{id}/edit")
    public UiPage edit(String id) {
        return source(id)
                .map(source -> new RegistrySourceFormPage(RegistrySourceDraft.of(source), false, null).render())
                .orElseGet(this::list);
    }

    @UiPost("/api/save")
    public UiPage save(Map<String, Object> body) {
        RegistrySourceDraft draft = RegistrySourceDraft.fromForm(body);
        RegistrySource existing = draft.id() == null ? null
                : source(draft.id()).orElse(null);
        try {
            registry.saveSource(draft.toSource(existing));
        } catch (RuntimeException e) {
            log.warn("Saving the registry '{}' failed: {}", draft.repository(), e.getMessage());
            return new RegistrySourceFormPage(draft, existing == null, screenMessageOf(e)).render();
        }
        return list();
    }

    @UiDelete("/api/{id}")
    public UiPage delete(String id) {
        sourceIdOrEmptyIfUnaddressable(id).ifPresent(registry::deleteSource);
        return list();
    }

    Optional<RegistrySource> source(String id) {
        return sourceIdOrEmptyIfUnaddressable(id).flatMap(registry::findSource);
    }

    Optional<RegistrySourceId> sourceIdOrEmptyIfUnaddressable(String value) {
        try {
            return Optional.of(RegistrySourceId.of(value));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }

    static String screenMessageOf(RuntimeException e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }
}
