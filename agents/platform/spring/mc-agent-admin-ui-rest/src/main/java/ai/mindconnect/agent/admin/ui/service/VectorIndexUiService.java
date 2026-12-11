package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.ui.page.VectorIndexFormPage;
import ai.mindconnect.agent.api.service.VectorStoreManagementService;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexKind;
import ai.mindconnect.vectorstore.domain.IndexView;

import java.util.Map;
import java.util.Optional;

/** The indexes tab of the vector stores screen: where the chunks of a template's stores are kept. */
@UiEndpoint(name = "VectorIndex", value = "/admin/vector-stores/indexes",
        routes = "ai.mindconnect.agent.admin.ui.route")
public class VectorIndexUiService {

    private final VectorStoreManagementService vectorStoreService;
    private final VectorStoreOverview overview;

    public VectorIndexUiService(VectorStoreManagementService vectorStoreService, VectorStoreOverview overview) {
        this.vectorStoreService = vectorStoreService;
        this.overview = overview;
    }

    @UiGet("/new")
    public UiPage newForm() {
        return new VectorIndexFormPage(null, vectorStoreService.systemDatabase()).render();
    }

    /** A built-in index opens as the host defines it; saving it moves it for this namespace. */
    @UiGet("/{name}/edit")
    public UiPage editForm(String name) {
        return new VectorIndexFormPage(vectorStoreService.index(name).orElse(null),
                vectorStoreService.systemDatabase()).render();
    }

    /** The kind or the database select changed: show the fields that now apply, keeping what was typed. */
    @UiPost("/kind-fields")
    public UiPatch kindFields(Map<String, Object> raw) {
        var body = new FormBody(raw);
        String name = body.str("name") == null ? null : body.str("name").trim();
        boolean passwordSet = name != null && vectorStoreService.index(name)
                .flatMap(i -> i.definition().password()).isPresent();
        return VectorIndexFormPage.kindFields(body, passwordSet, vectorStoreService.systemDatabase());
    }

    /** The overview, or a {@link UiPatch} toast that keeps the form. */
    @UiPost
    public UiResponse save(Map<String, Object> raw) {
        var body = new FormBody(raw);
        String name = body.str("name") == null ? null : body.str("name").trim();
        String password = body.str("password");
        IndexDefinition index;
        // Hidden groups are submitted too; only the fields of the chosen kind and database count.
        boolean pgvector = !IndexKind.FILE.wireName().equals(body.str("kind"));
        boolean ownDatabase = pgvector && VectorIndexFormPage.OWN_DATABASE.equals(body.str("database"));
        IndexView saved;
        try {
            index = new IndexDefinition(name, body.str("kind") == null ? null : IndexKind.fromWire(body.str("kind")),
                    Optional.ofNullable(pgvector ? body.str("table") : null),
                    Optional.ofNullable(ownDatabase ? body.str("url") : null),
                    Optional.ofNullable(ownDatabase ? body.str("user") : null),
                    // Left empty, the service keeps the password stored under this name.
                    Optional.ofNullable(!ownDatabase || password == null || password.isBlank() ? null : password),
                    Optional.ofNullable(pgvector ? null : body.str("directory")), body.str("description"));
            if (ownDatabase && index.url().isEmpty()) {
                return UiResponse.patch(UiPatch.of().toast(UiToast.error(
                        "A database of its own needs a JDBC URL — or choose the application's database.")
                        .title("Not saved")));
            }
            // Opened as it is saved: a wrong URL or a database without pgvector shows here, not at the next upload.
            saved = vectorStoreService.saveIndex(index);
        } catch (IllegalArgumentException e) {
            return UiResponse.patch(UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not saved")));
        }
        return UiResponse.page(overview.page("indexes").toast(UiToast.success("Index '" + index.name() + "' saved: "
                + saved.location())));
    }

    @UiDelete("/{name}")
    public UiPage delete(String name) {
        if (!vectorStoreService.deleteIndex(name)) {
            return overview.page("indexes")
                    .toast(UiToast.error("'" + name + "' is built in: it follows the server's settings."));
        }
        return overview.page("indexes");
    }
}
