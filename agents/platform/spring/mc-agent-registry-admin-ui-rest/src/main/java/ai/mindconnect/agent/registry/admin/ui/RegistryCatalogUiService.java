package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.domain.ImportMode;
import ai.mindconnect.agent.registry.domain.ImportReport;
import ai.mindconnect.agent.registry.domain.RegistryEntry;
import ai.mindconnect.agent.registry.domain.RegistryIndex;
import ai.mindconnect.agent.registry.domain.RegistryItemType;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.ui.endpoint.UiBody;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.model.UiPage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What one registry offers, searched and refreshed, and the import and the
 * removal of its entries; the registries themselves are {@link RegistryUiService}'s.
 *
 * <p>Pages live under {@code /registry}, the actions behind them under
 * {@code /registry/api}, as on the registries' screen.
 */
@UiEndpoint(name = "RegistryCatalog", value = RegistryListPage.BASE)
public class RegistryCatalogUiService {

    private static final Logger log = LoggerFactory.getLogger(RegistryCatalogUiService.class);

    private final RegistryService registry;
    /** The list a missing registry falls back to, and the lookups both screens share. */
    private final RegistryUiService registryScreen;

    public RegistryCatalogUiService(RegistryService registry, RegistryUiService registryScreen) {
        this.registry = registry;
        this.registryScreen = registryScreen;
    }

    @UiGet("/{id}")
    public UiPage browsePage(String id) {
        return browse(id, null, null);
    }

    @UiGet("/api/{id}")
    public UiPage browse(String id) {
        return browse(id, null, null);
    }

    @UiPost("/api/{id}/search")
    public UiPage search(String id, Map<String, Object> body) {
        return browse(id, text(body.get("q")), typeOf(body.get("type")));
    }

    @UiPost("/api/{id}/refresh")
    public UiPage refresh(String id) {
        registryScreen.sourceId(id).ifPresent(registry::refresh);
        return browse(id, null, null);
    }

    /**
     * Imports an entry straight from the catalog and answers with the catalog
     * again — the report above the list, the row now marked as here.
     *
     * <p>The body is the browse screen's search form, so the list that comes
     * back is the one the button was pressed in and not the unfiltered top of
     * the registry. A package imported from here brings everything it lists
     * that is new; leaving members out is what its Contents tab is for.
     */
    @UiPost("/api/{id}/install/{entryId}")
    public UiPage install(String id, String entryId,
                          @UiQuery(fallback = "SKIP_EXISTING") String mode,
                          @UiBody(required = false) Map<String, Object> body) {
        Optional<RegistrySource> found = registryScreen.source(id);
        if (found.isEmpty()) {
            return registryScreen.list();
        }
        String query = body == null ? null : text(body.get("q"));
        RegistryItemType type = typeOf(body == null ? null : body.get("type"));
        try {
            Optional<RegistryEntry> entry = registry.index(found.get().id()).find(entryId);
            ImportReport report = registry.importEntry(found.get().id(), entryId, modeOf(mode), Set.of());
            return browse(id, query, type, new RegistryOutcome(
                    entry.map(RegistryEntry::name).orElse(entryId),
                    entry.map(RegistryEntry::type).orElse(null), report, null));
        } catch (RuntimeException e) {
            log.warn("Importing '{}' from registry '{}' failed: {}", entryId, id, e.getMessage());
            return browse(id, query, type, new RegistryOutcome(entryId, null, null, RegistryUiService.message(e)));
        }
    }

    /**
     * Imports everything of one kind the catalog is showing that is not here
     * yet — the rubric's own button — and answers with the catalog again.
     *
     * <p>The set is recomputed here from the search the body carries, not taken
     * from the page: what the button counted is what the screen showed when it
     * was drawn, and the store may have moved since. Recomputing means the
     * import does what the label promises at the moment it is pressed.
     */
    @UiPost("/api/{id}/install-group/{kind}")
    public UiPage installGroup(String id, String kind,
                               @UiBody(required = false) Map<String, Object> body) {
        Optional<RegistrySource> found = registryScreen.source(id);
        if (found.isEmpty()) {
            return registryScreen.list();
        }
        String query = body == null ? null : text(body.get("q"));
        RegistryItemType type = typeOf(body == null ? null : body.get("type"));
        RegistryItemType group = typeOf(kind);
        if (group == null) {
            return browse(id, query, type);
        }
        String what = RegistryBrowsePage.groupTitle(group);
        try {
            List<String> missing = missingOf(found.get(), group, query, type);
            ImportReport report = registry.importEntries(found.get().id(), missing,
                    ImportMode.SKIP_EXISTING);
            return browse(id, query, type, new RegistryOutcome(what, group, report, null));
        } catch (RuntimeException e) {
            log.warn("Importing the {} of registry '{}' failed: {}", what, id, e.getMessage());
            return browse(id, query, type, new RegistryOutcome(what, group, null, RegistryUiService.message(e)));
        }
    }

    /**
     * The entries of one kind that the catalog is showing and this installation
     * could install but has not — the rubric's button, in ids.
     */
    private List<String> missingOf(RegistrySource source, RegistryItemType group,
                                   String query, RegistryItemType filter) {
        return registry.index(source.id()).search(query, filter).stream()
                .filter(entry -> entry.type() == group)
                .filter(entry -> {
                    RegistryService.EntryStatus entryStatus = registry.status(entry);
                    return entryStatus.installable() && !entryStatus.present();
                })
                .map(RegistryEntry::id)
                .toList();
    }

    private UiPage browse(String id, String query, RegistryItemType type) {
        return browse(id, query, type, null);
    }

    private UiPage browse(String id, String query, RegistryItemType type, RegistryOutcome outcome) {
        Optional<RegistrySource> found = registryScreen.source(id);
        if (found.isEmpty()) {
            return registryScreen.list();
        }
        RegistrySource source = found.get();
        RegistryIndex index;
        try {
            index = registry.index(source.id());
        } catch (RuntimeException e) {
            log.warn("Reading the registry {} failed: {}", source.coordinates(), e.getMessage());
            return UiPage.of(RegistryListPage.BASE + "/" + id,
                    new RegistryUnreadablePage(source, RegistryUiService.message(e)).render());
        }
        List<RegistryEntry> entries = index.search(query, type);
        return UiPage.of(RegistryListPage.BASE + "/" + id,
                new RegistryBrowsePage(source, index, entries, query, type, registry::status,
                        outcome).render());
    }

    @UiGet("/api/{id}/entry/{entryId}")
    public UiPage entry(String id, String entryId) {
        // Nobody has chosen yet: the view unticks what something else still uses.
        return entryPage(id, entryId, null, null, null);
    }

    /**
     * Imports the entry and shows what happened. A page rather than a patch:
     * an import changes the agents, workflows and configs of this installation,
     * and the report is the record of it — it should survive a click, not
     * vanish with the next one.
     *
     * <p>For a package the body is its Contents tab: an unticked Import box
     * leaves that entry out.
     */
    @UiPost("/api/{id}/import/{entryId}")
    public UiPage importEntry(String id, String entryId,
                              @UiQuery(fallback = "SKIP_EXISTING") String mode,
                              @UiBody(required = false) Map<String, Object> body) {
        Optional<RegistrySource> found = registryScreen.source(id);
        if (found.isEmpty()) {
            return registryScreen.list();
        }
        Set<String> excluded = RegistryEntryPage.excludedFrom(body);
        try {
            ImportReport report = registry.importEntry(found.get().id(), entryId, modeOf(mode), excluded);
            return entryPage(id, entryId, excluded, report, null);
        } catch (RuntimeException e) {
            log.warn("Importing '{}' from registry '{}' failed: {}", entryId, id, e.getMessage());
            return entryPage(id, entryId, excluded, null, RegistryUiService.message(e));
        }
    }

    /**
     * Removes a package: deletes the entries included on its Contents tab that
     * are here, and shows what happened on the same page.
     */
    @UiPost("/api/{id}/remove/{entryId}")
    public UiPage removeEntry(String id, String entryId,
                              @UiBody(required = false) Map<String, Object> body) {
        Optional<RegistrySource> found = registryScreen.source(id);
        if (found.isEmpty()) {
            return registryScreen.list();
        }
        Set<String> kept = RegistryEntryPage.excludedFrom(body);
        try {
            ImportReport report = registry.removeEntry(found.get().id(), entryId, kept);
            return entryPage(id, entryId, kept, report, null);
        } catch (RuntimeException e) {
            log.warn("Removing '{}' of registry '{}' failed: {}", entryId, id, e.getMessage());
            return entryPage(id, entryId, kept, null, RegistryUiService.message(e));
        }
    }

    private UiPage entryPage(String id, String entryId, Set<String> excluded,
                             ImportReport report, String error) {
        Optional<RegistrySource> found = registryScreen.source(id);
        if (found.isEmpty()) {
            return registryScreen.list();
        }
        RegistrySource source = found.get();
        RegistryIndex index;
        try {
            index = registry.index(source.id());
        } catch (RuntimeException e) {
            return UiPage.of(RegistryListPage.BASE + "/" + id,
                    new RegistryUnreadablePage(source, RegistryUiService.message(e)).render());
        }
        Optional<RegistryEntry> entry = index.find(entryId);
        if (entry.isEmpty()) {
            return browse(id, null, null);
        }
        RegistryService.PackageContents contents = null;
        String contentsError = null;
        if (entry.get().type() == RegistryItemType.PACKAGE) {
            try {
                contents = registry.packageContents(source.id(), entry.get());
            } catch (RuntimeException e) {
                // The details and the import still work; only the list tab says why it is empty.
                log.warn("Reading package '{}' from {} failed: {}", entryId, source.coordinates(), e.getMessage());
                contentsError = RegistryUiService.message(e);
            }
        }
        return UiPage.of(RegistryListPage.BASE + "/" + id + "/entry/" + entryId,
                new RegistryEntryPage(source, index, entry.get(), registry::status,
                        contents, contentsError, excluded, report, error).render());
    }

    /** A form value as text, or null when it was not sent at all. */
    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static RegistryItemType typeOf(Object value) {
        if (value == null || value.toString().isBlank()) return null;
        try {
            return RegistryItemType.fromWire(value.toString());
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private static ImportMode modeOf(String value) {
        try {
            return ImportMode.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException unknown) {
            return ImportMode.SKIP_EXISTING;
        }
    }
}
