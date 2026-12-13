package ai.mindconnect.agent.admin.ui.vectorstore;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.api.service.VectorStoreManagementService;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexKind;
import ai.mindconnect.vectorstore.domain.IndexView;

import java.util.Map;
import java.util.Optional;

/**
 * Vector stores screen, Indexes tab: the endpoints of the indexes that keep the chunks of a
 * template's stores.
 */
@UiEndpoint(name = "VectorIndex", value = "/admin/vector-stores/indexes",
        routes = "ai.mindconnect.agent.admin.ui.route")
public class VectorIndexUiService {

    private final VectorStoreManagementService vectorStoreService;
    private final VectorStoreUiService overview;

    public VectorIndexUiService(VectorStoreManagementService vectorStoreService, VectorStoreUiService overview) {
        this.vectorStoreService = vectorStoreService;
        this.overview = overview;
    }

    @UiGet("/new")
    public UiPage newForm() {
        return new VectorIndexFormPage(null, vectorStoreService.systemDatabase()).render();
    }

    @UiGet("/{name}/edit")
    public UiPage editForm(String name) {
        return new VectorIndexFormPage(vectorStoreService.index(name).orElse(null),
                vectorStoreService.systemDatabase()).render();
    }

    @UiPost("/kind-fields")
    public UiPatch kindFields(Map<String, Object> raw) {
        var body = new FormBody(raw);
        String name = body.str("name") == null ? null : body.str("name").trim();
        boolean passwordSet = name != null && vectorStoreService.index(name)
                .flatMap(i -> i.definition().password()).isPresent();
        return VectorIndexFormPage.kindFields(body, passwordSet, vectorStoreService.systemDatabase());
    }

    @UiPost
    public UiResponse save(Map<String, Object> raw) {
        var body = new FormBody(raw);
        String name = body.str("name") == null ? null : body.str("name").trim();
        String password = body.str("password");
        IndexDefinition index;
        boolean pgvector = !IndexKind.FILE.wireName().equals(body.str("kind"));
        boolean ownDatabase = pgvector && VectorIndexFormPage.OWN_DATABASE.equals(body.str("database"));
        IndexView saved;
        try {
            index = new IndexDefinition(name, body.str("kind") == null ? null : IndexKind.fromWire(body.str("kind")),
                    Optional.ofNullable(pgvector ? body.str("table") : null),
                    Optional.ofNullable(ownDatabase ? body.str("url") : null),
                    Optional.ofNullable(ownDatabase ? body.str("user") : null),
                    Optional.ofNullable(!ownDatabase || password == null || password.isBlank() ? null : password),
                    Optional.ofNullable(pgvector ? null : body.str("directory")), body.str("description"));
            if (ownDatabase && index.url().isEmpty()) {
                return UiResponse.patch(UiPatch.of().toast(UiToast.error(
                        "A database of its own needs a JDBC URL — or choose the application's database.")
                        .title("Not saved")));
            }
            saved = vectorStoreService.saveIndex(index);
        } catch (IllegalArgumentException e) {
            return UiResponse.patch(UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not saved")));
        }
        return UiResponse.page(overview.overview("indexes").toast(UiToast.success("Index '" + index.name() + "' saved: "
                + saved.location())));
    }

    @UiDelete("/{name}")
    public UiPage delete(String name) {
        if (!vectorStoreService.deleteIndex(name)) {
            return overview.overview("indexes")
                    .toast(UiToast.error("'" + name + "' is built in: it follows the server's settings."));
        }
        return overview.overview("indexes");
    }
}
