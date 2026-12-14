package ai.mindconnect.agent.admin.ui.vectorstore;

import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreEditingService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService;
import ai.mindconnect.ui.endpoint.UiUploaded;
import ai.mindconnect.ui.endpoint.UiUploadedFile;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.admin.vectorstore.FileUsageService;
import ai.mindconnect.agent.admin.vectorstore.VectorStoreContents;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreIngestionService;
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
import java.util.Optional;
import java.util.function.Supplier;

/** Vector stores screen: the overview with its tabs, the stores and their contents. */
@UiEndpoint(name = "VectorStore", value = VectorStoreUiService.PAGE, routes = "ai.mindconnect.agent.admin.ui.route")
public class VectorStoreUiService {

    public static final String PAGE = "/admin/vector-stores";
    public static final String UPLOAD_FIELD = "vs-upload";

    private static final int PAGE_SIZE = 20;

    private final VectorStoreEditingService editing;
    private final VectorStoreContentService content;
    private final VectorStoreIngestionService ingestion;
    private final VectorStoreContents contents;
    private final FileUsageService fileUsage;
    private final ManagementRuntime runtime;
    private final CurrentCaller currentCaller;

    public VectorStoreUiService(VectorStoreEditingService editing, VectorStoreContentService content,
                                VectorStoreIngestionService ingestion, VectorStoreContents contents,
                                FileUsageService fileUsage, ManagementRuntime runtime, CurrentCaller currentCaller) {
        this.editing = editing;
        this.content = content;
        this.ingestion = ingestion;
        this.contents = contents;
        this.fileUsage = fileUsage;
        this.runtime = runtime;
        this.currentCaller = currentCaller;
    }

    @UiGet
    public UiPage list() {
        return overview("templates");
    }

    public UiPage overview(String openTab) {
        UserId asking = currentCaller.require();
        var readableFiles = runtime.get(FileStore.class).list().stream().filter(file -> file.readableBy(asking.value())).toList();
        List<IndexView> indexes = List.of();
        String indexesUnavailable = null;
        try {
            indexes = editing.indexes();
        } catch (RuntimeException e) {
            indexesUnavailable = e.getMessage();
        }
        return new VectorStoreOverviewPage(vectorStoreService().findTemplates(), indexes, indexesUnavailable,
                contents.summaries(), readableFiles, fileUsage.of(asking), openTab).render();
    }

    @UiGet("/header")
    public UiPatch header(@UiQuery String tab) {
        return UiPatch.of().patch(UiPatch.Operation.replace(VectorStoreOverviewPage.HEADER_ID,
                VectorStoreOverviewPage.header(tab)));
    }

    @UiGet("/stores/new")
    public UiPage newStore() {
        return new VectorStoreFormPage(vectorStoreService().findTemplates().stream()
                .map(VectorStoreTemplate::name).toList()).render();
    }

    @UiPost("/stores")
    public UiPage createStore(Map<String, Object> raw) {
        var body = new FormBody(raw);
        String name = body.str("name");
        if (name == null || name.isBlank()) {
            return overview("stores");
        }
        return onStore(name, () -> {
            editing.createStore(name, body.str("template"));
            return overview("stores");
        });
    }

    @UiGet("/stores/{name}")
    public UiPage detail(String name, @UiQuery String tab, @UiQuery String entry) {
        return onStore(name, () -> detailPage(name, entry).opening(tab).render());
    }

    @UiGet("/stores/{name}/entries/table")
    public UiPatch entriesPage(String name, @UiQuery String q, @UiQuery Integer page) {
        return UiPatch.of().patch(UiPatch.Operation.replace(
                VectorStoreEntryTableComponent.ID, entriesTable(name, q, shownPage(page))));
    }

    @UiPost("/stores/{name}/entries/search")
    public UiPatch searchEntries(String name, Map<String, Object> raw) {
        return entriesPage(name, new FormBody(raw).str("q"), 1);
    }

    @UiGet("/stores/{name}/chunks/table")
    public UiPatch chunksPage(String name, @UiQuery String q, @UiQuery String entry, @UiQuery Integer page) {
        return UiPatch.of().patch(UiPatch.Operation.replace(
                VectorStoreChunkTableComponent.ID, chunksTable(name, q, entry, shownPage(page))));
    }

    @UiPost("/stores/{name}/chunks/search")
    public UiPatch searchChunks(String name, Map<String, Object> raw) {
        var body = new FormBody(raw);
        return chunksPage(name, body.str("q"), body.str("entry"), 1);
    }

    @UiPost("/stores/{name}/upload")
    public UiPage upload(String name, @UiUploaded(value = UPLOAD_FIELD, required = true) List<UiUploadedFile> files) {
        return onStore(name, () -> {
            vectorStoreService().get(name);
            StringBuilder message = new StringBuilder();
            for (UiUploadedFile file : files) {
                String fileName = file.name() == null ? "upload.bin" : file.name();
                try (var content = file.content().open()) {
                    message.append(ingestion.ingestUpload(name, fileName, file.contentType(), content,
                            currentCaller.require())).append('\n');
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
            content.removeEntry(name, fileId);
            return detailPage(name, null).opening("search").render();
        });
    }

    @UiDelete("/stores/{name}")
    public UiPage deleteStore(String name) {
        return onStore(name, () -> {
            vectorStoreService().deleteDefinition(name);
            return overview("stores");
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
            result = new VectorStoreHitTableComponent(content.search(name, query, topK, minScore,
                    Optional.empty(), List.of())).render();
        } catch (RuntimeException e) {
            result = VectorStoreHitTableComponent.failed(e.getMessage());
        }
        return detailPage(name, null).opening("search").searched(query, result).render();
    }

    private VectorStoreDetailPage detailPage(String name, String entry) {
        VectorStore store = vectorStoreService().get(name);
        String indexName = store.indexName();
        String location = editing.index(indexName).map(IndexView::location)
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

    private static int shownPage(Integer page) {
        return page == null ? 0 : Math.max(page - 1, 0);
    }

    private UiPage onStore(String name, Supplier<UiPage> body) {
        try {
            return body.get();
        } catch (NoSuchElementException e) {
            return overview("stores").toast(UiToast.error("There is no store '" + name + "'."));
        } catch (AccessDeniedException e) {
            return overview("stores").toast(UiToast.error("You may not "
                    + e.action().name().toLowerCase(Locale.ROOT) + " store '" + name + "'."));
        } catch (IllegalArgumentException e) {
            return overview("stores").toast(UiToast.error(e.getMessage()));
        }
    }

    /** @throws NotConfiguredException where the application has no vector stores */
    private VectorStoreService vectorStoreService() {
        return runtime.find(VectorStoreService.class).orElseThrow(() -> new NotConfiguredException("Vector stores"));
    }
}
