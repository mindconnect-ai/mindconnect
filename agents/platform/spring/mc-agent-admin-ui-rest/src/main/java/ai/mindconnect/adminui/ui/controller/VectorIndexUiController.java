package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.page.VectorIndexFormPage;
import ai.mindconnect.agentrest.service.VectorStoreRestService;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexKind;
import ai.mindconnect.vectorstore.domain.IndexView;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Optional;

/** The indexes tab of the vector stores screen: where the chunks of a template's stores are kept. */
@RestController
@RequestMapping("/admin/vector-stores/indexes")
public class VectorIndexUiController {

    private final VectorStoreRestService vectorStoreService;
    private final VectorStoreOverview overview;

    VectorIndexUiController(VectorStoreRestService vectorStoreService, VectorStoreOverview overview) {
        this.vectorStoreService = vectorStoreService;
        this.overview = overview;
    }

    @GetMapping("/new")
    public UiPage newIndex() {
        return new VectorIndexFormPage(null, vectorStoreService.systemDatabase()).render();
    }

    /** A built-in index opens as the host defines it; saving it moves it for this namespace. */
    @GetMapping("/{name}/edit")
    public UiPage editIndex(@PathVariable String name) {
        return new VectorIndexFormPage(vectorStoreService.index(name).orElse(null),
                vectorStoreService.systemDatabase()).render();
    }

    /** The kind or the database select changed: show the fields that now apply, keeping what was typed. */
    @PostMapping("/kind-fields")
    public UiPatch indexKindFields(@RequestBody Map<String, Object> raw) {
        var body = new FormBody(raw);
        String name = body.str("name") == null ? null : body.str("name").trim();
        boolean passwordSet = name != null && vectorStoreService.index(name)
                .flatMap(i -> i.definition().password()).isPresent();
        return VectorIndexFormPage.kindFields(body, passwordSet, vectorStoreService.systemDatabase());
    }

    @PostMapping
    public Object saveIndex(@RequestBody Map<String, Object> raw) {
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
                return UiPatch.of().toast(UiToast.error(
                        "A database of its own needs a JDBC URL — or choose the application's database.")
                        .title("Not saved"));
            }
            // Opened as it is saved: a wrong URL or a database without pgvector shows here, not at the next upload.
            saved = vectorStoreService.saveIndex(index);
        } catch (IllegalArgumentException e) {
            return UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not saved"));
        }
        return overview.page("indexes").toast(UiToast.success("Index '" + index.name() + "' saved: "
                + saved.location()));
    }

    @DeleteMapping("/{name}")
    public UiPage deleteIndex(@PathVariable String name) {
        if (!vectorStoreService.deleteIndex(name)) {
            return overview.page("indexes")
                    .toast(UiToast.error("'" + name + "' is built in: it follows the server's settings."));
        }
        return overview.page("indexes");
    }
}
