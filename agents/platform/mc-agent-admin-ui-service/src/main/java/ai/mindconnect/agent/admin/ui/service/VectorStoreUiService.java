package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiUploaded;
import ai.mindconnect.ui.endpoint.UiUploadedFile;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.ui.component.VectorStoreChunkTableComponent;
import ai.mindconnect.agent.admin.ui.component.VectorStoreEntryTableComponent;
import ai.mindconnect.agent.admin.ui.component.VectorStoreHitTableComponent;
import ai.mindconnect.agent.admin.ui.page.VectorStoreDetailPage;
import ai.mindconnect.agent.admin.ui.page.VectorStoreFormPage;
import ai.mindconnect.agent.admin.ui.page.VectorStoreOverviewPage;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.api.service.VectorStoreContents;
import ai.mindconnect.agent.api.service.VectorStoreManagementService;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.in.VectorStore;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Supplier;

/**
 * The vector stores overview and the store instances created from templates.
 * Everything goes through the {@link VectorStoreManagementService} the REST API uses,
 * so what the screen shows is what the API and the tools do.
 *
 * <p>The vector store service asks the installation's access policy itself: a
 * store the caller may not read — another user's chat upload store, a knowledge
 * base granted to others — is neither listed nor opened, searched, filled or
 * deleted; it answers as one that does not exist. What the caller may see but
 * not do is refused with a note.
 */
@UiEndpoint(name = "VectorStore", value = VectorStoreUiService.PAGE, routes = "ai.mindconnect.agent.admin.ui.route")
public class VectorStoreUiService {

    /** The screen's address, in the browser and for its endpoints. */
    public static final String PAGE = "/admin/vector-stores";
    /** The field of a store's upload. */
    public static final String UPLOAD_FIELD = "vs-upload";

    private static final int PAGE_SIZE = 20;

    private final VectorStoreManagementService vectorStoreService;
    private final VectorStoreContents contents;
    /** Who is asking; refuses a signed-out caller, which the host answers with 401. */
    private final Supplier<UserId> caller;
    private final VectorStoreOverview overview;

    public VectorStoreUiService(VectorStoreManagementService vectorStoreService, VectorStoreContents contents,
                                Supplier<UserId> caller, VectorStoreOverview overview) {
        this.vectorStoreService = vectorStoreService;
        this.contents = contents;
        this.caller = caller;
        this.overview = overview;
    }

    @UiGet
    public UiPage list() {
        return overview.page("templates");
    }

    /** The header with the action of the tab {@code tab}. */
    @UiGet("/header")
    public UiPatch header(@UiQuery String tab) {
        return UiPatch.of().patch(UiPatch.Operation.replace(VectorStoreOverviewPage.HEADER_ID,
                VectorStoreOverviewPage.header(tab)));
    }

    @UiGet("/stores/new")
    public UiPage newStore() {
        return new VectorStoreFormPage(vectorStoreService.templates().stream()
                .map(VectorStoreTemplate::name).toList()).render();
    }

    @UiPost("/stores")
    public UiPage createStore(Map<String, Object> raw) {
        var body = new FormBody(raw);
        String name = body.str("name");
        if (name == null || name.isBlank()) {
            return overview.page("stores");
        }
        return onStore(name, () -> {
            vectorStoreService.createStore(name, body.str("template"));
            return overview.page("stores");
        });
    }

    /** The store's page opening {@code tab}; {@code entry} limits the chunks to one entry. */
    @UiGet("/stores/{name}")
    public UiPage detail(String name, @UiQuery String tab, @UiQuery String entry) {
        return onStore(name, () -> detailPage(name, entry).opening(tab).render());
    }

    /** {@code page} counts from 1, as the table does; none is the first. */
    @UiGet("/stores/{name}/entries/table")
    public UiPatch entriesPage(String name, @UiQuery String q, @UiQuery Integer page) {
        return UiPatch.of().patch(UiPatch.Operation.replace(
                VectorStoreEntryTableComponent.ID, entriesTable(name, q, shownPage(page))));
    }

    /** The search field: a new search starts on page 1. */
    @UiPost("/stores/{name}/entries/search")
    public UiPatch searchEntries(String name, Map<String, Object> raw) {
        return entriesPage(name, new FormBody(raw).str("q"), 1);
    }

    /** {@code page} counts from 1, as the table does; none is the first. */
    @UiGet("/stores/{name}/chunks/table")
    public UiPatch chunksPage(String name, @UiQuery String q, @UiQuery String entry, @UiQuery Integer page) {
        return UiPatch.of().patch(UiPatch.Operation.replace(
                VectorStoreChunkTableComponent.ID, chunksTable(name, q, entry, shownPage(page))));
    }

    /** The search field and the entry choice: a new search starts on page 1. */
    @UiPost("/stores/{name}/chunks/search")
    public UiPatch searchChunks(String name, Map<String, Object> raw) {
        var body = new FormBody(raw);
        return chunksPage(name, body.str("q"), body.str("entry"), 1);
    }

    /**
     * Ingests the files of the {@value #UPLOAD_FIELD} field into the store. A file that fails is named in the note;
     * the others still go in.
     */
    @UiPost("/stores/{name}/upload")
    public UiPage upload(String name, @UiUploaded(value = UPLOAD_FIELD, required = true) List<UiUploadedFile> files) {
        return onStore(name, () -> {
            vectorStoreService.store(name);
            StringBuilder message = new StringBuilder();
            for (UiUploadedFile file : files) {
                String fileName = file.name() == null ? "upload.bin" : file.name();
                try (var content = file.content().open()) {
                    message.append(vectorStoreService.ingestUpload(name, fileName, file.contentType(), content,
                            caller.get())).append('\n');
                } catch (Exception e) {
                    message.append(fileName).append(": failed — ").append(e.getMessage()).append('\n');
                }
            }
            return detailPage(name, null).opening("entries").saying(message.toString().stripTrailing()).render();
        });
    }

    @UiPost("/stores/{name}/search")
    public UiPage search(String name, Map<String, Object> raw) {
        return onStore(name, () -> searched(name, new FormBody(raw)));
    }

    @UiDelete("/stores/{name}/files")
    public UiPage deleteFile(String name, @UiQuery(value = "file", required = true) String fileId) {
        return onStore(name, () -> {
            vectorStoreService.removeEntry(name, fileId);
            return detailPage(name, null).opening("search").render();
        });
    }

    @UiDelete("/stores/{name}")
    public UiPage deleteStore(String name) {
        return onStore(name, () -> {
            vectorStoreService.deleteStore(name);
            return overview.page("stores");
        });
    }

    private UiPage searched(String name, FormBody body) {
        String query = body.str("query");
        if (query == null || query.isBlank()) {
            return detailPage(name, null).opening("search").render();
        }
        int topK = Math.max(1, Math.min(body.num("topK", 5), 50));
        double minScore = Math.max(0, Math.min(body.num("minScore", 0), 100)) / 100.0;
        UiNode result;
        try {
            result = new VectorStoreHitTableComponent(vectorStoreService.search(name, query, topK, minScore)).render();
        } catch (RuntimeException e) {
            result = VectorStoreHitTableComponent.failed(e.getMessage());
        }
        return detailPage(name, null).opening("search").searched(query, result).render();
    }

    /** The store's page with both tables on their first page; {@code entry} limits the chunks to one entry. */
    private VectorStoreDetailPage detailPage(String name, String entry) {
        VectorStore store = vectorStoreService.store(name);
        String indexName = store.indexName();
        String location = vectorStoreService.index(indexName).map(IndexView::location)
                .orElse("unknown (there is no index '" + indexName + "')");
        return new VectorStoreDetailPage(name, store.definition(), indexName, location,
                entriesTable(name, null, 0), chunksTable(name, null, entry, 0));
    }

    private UiNode entriesTable(String name, String q, int page) {
        try {
            return new VectorStoreEntryTableComponent(name, q, contents.entries(name, q, page, PAGE_SIZE)).render();
        } catch (RuntimeException e) {
            return VectorStoreEntryTableComponent.unavailable(e.getMessage());
        }
    }

    private UiNode chunksTable(String name, String q, String entry, int page) {
        String selected = entry == null || entry.isBlank() ? null : entry;
        try {
            return new VectorStoreChunkTableComponent(name, q, selected, contents.entryNames(name),
                    contents.chunks(name, selected, q, page, PAGE_SIZE)).render();
        } catch (RuntimeException e) {
            return VectorStoreChunkTableComponent.unavailable(e.getMessage());
        }
    }

    /** The table numbers its pages from 1, the contents from 0. */
    private static int shownPage(Integer page) {
        return page == null ? 0 : Math.max(page - 1, 0);
    }

    /**
     * What {@code body} answers, or the store overview with a note: "no such store" for a store the caller may
     * not read, else why it was refused — an action the caller may not take, a name that does not check out.
     */
    private UiPage onStore(String name, Supplier<UiPage> body) {
        try {
            return body.get();
        } catch (NoSuchElementException e) {
            return overview.page("stores").toast(UiToast.error("There is no store '" + name + "'."));
        } catch (AccessDeniedException e) {
            return overview.page("stores").toast(UiToast.error("You may not "
                    + e.action().name().toLowerCase(Locale.ROOT) + " store '" + name + "'."));
        } catch (IllegalArgumentException e) {
            return overview.page("stores").toast(UiToast.error(e.getMessage()));
        }
    }
}
