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

/**
 * The registry screen: the registries this installation knows, and adding,
 * changing and removing one. What each of them offers, and the import, is
 * {@link RegistryCatalogUiService}.
 *
 * <p>Pages live under {@code /registry}, the actions behind them under
 * {@code /registry/api} — the split the MCP gateway and the workflow admin
 * use, so a host's layout advice can wrap the pages and leave the rest alone.
 */
@UiEndpoint(name = "Registry", value = RegistryListView.BASE)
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
        return UiPage.of(RegistryListView.BASE, new RegistryListView(registry.sources()).render());
    }

    @UiGet("/api/new")
    public UiPage newSource() {
        return UiPage.of(RegistryListView.BASE + "/new",
                new RegistrySourceFormView(RegistrySourceDraft.empty(), true, null).render());
    }

    /** The form of a new registry at its own address. */
    @UiGet("/new")
    public UiPage newSourceScreen() {
        return newSource();
    }

    @UiGet("/api/{id}/edit")
    public UiPage edit(String id) {
        return source(id)
                .map(source -> UiPage.of(RegistryListView.BASE + "/" + id + "/edit",
                        new RegistrySourceFormView(RegistrySourceDraft.of(source), false, null).render()))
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
            return UiPage.of(RegistryListView.BASE + (existing == null ? "/new" : "/" + draft.id() + "/edit"),
                    new RegistrySourceFormView(draft, existing == null, message(e)).render());
        }
        return list();
    }

    @UiDelete("/api/{id}")
    public UiPage delete(String id) {
        sourceId(id).ifPresent(registry::deleteSource);
        return list();
    }

    /** The registry under {@code id}, or empty when there is none or the text could not name one. */
    Optional<RegistrySource> source(String id) {
        return sourceId(id).flatMap(registry::findSource);
    }

    /**
     * The id from a URL, or empty when the text could not address a registry at
     * all. Empty rather than thrown: an address nobody could have configured is
     * simply not found, and a form being re-rendered must not fail again on the
     * same text.
     */
    Optional<RegistrySourceId> sourceId(String value) {
        try {
            return Optional.of(RegistrySourceId.of(value));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }

    /** What to put on screen for a failure — the exception's words, or its name. */
    static String message(RuntimeException e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }
}
