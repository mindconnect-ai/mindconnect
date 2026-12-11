package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.component.VectorStoreChunksComponent;
import ai.mindconnect.adminui.ui.component.VectorStoreEntriesComponent;
import ai.mindconnect.adminui.ui.component.VectorStoreHitsComponent;
import ai.mindconnect.adminui.ui.page.VectorStoreDetailPage;
import ai.mindconnect.adminui.ui.page.VectorStoreFormPage;
import ai.mindconnect.adminui.ui.page.VectorStoreOverviewPage;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agentrest.auth.CurrentUsers;
import ai.mindconnect.agentrest.service.VectorStoreContents;
import ai.mindconnect.agentrest.service.VectorStoreRestService;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Supplier;

/**
 * Admin UI for vector stores: the overview and the store instances created
 * from templates. Everything goes through the {@link VectorStoreRestService} the
 * REST API uses, so what the screen shows is what the API and the tools do.
 *
 * <p>The vector store service asks the installation's access policy itself: a
 * store the caller may not read — another user's chat upload store, a knowledge
 * base granted to others — is neither listed nor opened, searched, filled or
 * deleted; it answers as one that does not exist. What the caller may see but
 * not do is refused with a note.
 */
@RestController
@RequestMapping("/admin/vector-stores")
public class VectorStoreUiController {

    private static final int PAGE_SIZE = 20;

    private final VectorStoreRestService vectorStoreService;
    private final VectorStoreContents contents;
    private final CurrentUsers currentUsers;
    private final VectorStoreOverview overview;

    VectorStoreUiController(VectorStoreRestService vectorStoreService, VectorStoreContents contents,
                            CurrentUsers currentUsers, VectorStoreOverview overview) {
        this.vectorStoreService = vectorStoreService;
        this.contents = contents;
        this.currentUsers = currentUsers;
        this.overview = overview;
    }

    @GetMapping
    public UiPage list() {
        return overview.page("templates");
    }

    @GetMapping("/header")
    public UiPatch headerPatch(@RequestParam(required = false) String tab) {
        return UiPatch.of().patch(UiPatch.Operation.replace(VectorStoreOverviewPage.HEADER_ID,
                VectorStoreOverviewPage.header(tab)));
    }

    @GetMapping("/stores/new")
    public UiPage newStore() {
        return new VectorStoreFormPage(vectorStoreService.templates().stream()
                .map(VectorStoreTemplate::name).toList()).render();
    }

    @PostMapping("/stores")
    public UiPage createStore(@RequestBody Map<String, Object> raw) {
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

    @GetMapping("/stores/{name}")
    public UiPage storeDetail(@PathVariable String name,
                              @RequestParam(required = false) String tab,
                              @RequestParam(required = false) String entry) {
        return onStore(name, () -> detail(name, entry).opening(tab).render());
    }

    /** The store's page with both tables on their first page; {@code entry} limits the chunks to one entry. */
    private VectorStoreDetailPage detail(String name, String entry) {
        VectorStore store = vectorStoreService.store(name);
        String indexName = store.indexName();
        String location = vectorStoreService.index(indexName).map(IndexView::location)
                .orElse("unknown (there is no index '" + indexName + "')");
        return new VectorStoreDetailPage(name, store.definition(), indexName, location,
                entriesTable(name, null, 0), chunksTable(name, null, entry, 0));
    }

    private UiNode entriesTable(String name, String q, int page) {
        try {
            return new VectorStoreEntriesComponent(name, q, contents.entries(name, q, page, PAGE_SIZE)).render();
        } catch (RuntimeException e) {
            return VectorStoreEntriesComponent.unavailable(e.getMessage());
        }
    }

    private UiNode chunksTable(String name, String q, String entry, int page) {
        String selected = entry == null || entry.isBlank() ? null : entry;
        try {
            return new VectorStoreChunksComponent(name, q, selected, contents.entryNames(name),
                    contents.chunks(name, selected, q, page, PAGE_SIZE)).render();
        } catch (RuntimeException e) {
            return VectorStoreChunksComponent.unavailable(e.getMessage());
        }
    }

    @GetMapping("/stores/{name}/entries/table")
    public UiPatch entriesPage(@PathVariable String name,
                               @RequestParam(required = false) String q,
                               @RequestParam(required = false) Integer page) {
        return UiPatch.of().patch(UiPatch.Operation.replace(
                VectorStoreEntriesComponent.ID, entriesTable(name, q, shownPage(page))));
    }

    /** The table numbers its pages from 1, the contents from 0. */
    private static int shownPage(Integer page) {
        return page == null ? 0 : Math.max(page - 1, 0);
    }

    /** The search field: a new search starts on page 1. */
    @PostMapping("/stores/{name}/entries/search")
    public UiPatch searchEntries(@PathVariable String name, @RequestBody Map<String, Object> raw) {
        return entriesPage(name, new FormBody(raw).str("q"), 1);
    }

    @GetMapping("/stores/{name}/chunks/table")
    public UiPatch chunksPage(@PathVariable String name,
                              @RequestParam(required = false) String q,
                              @RequestParam(required = false) String entry,
                              @RequestParam(required = false) Integer page) {
        return UiPatch.of().patch(UiPatch.Operation.replace(
                VectorStoreChunksComponent.ID, chunksTable(name, q, entry, shownPage(page))));
    }

    /** The search field and the entry choice: a new search starts on page 1. */
    @PostMapping("/stores/{name}/chunks/search")
    public UiPatch searchChunks(@PathVariable String name, @RequestBody Map<String, Object> raw) {
        var body = new FormBody(raw);
        return chunksPage(name, body.str("q"), body.str("entry"), 1);
    }

    @PostMapping("/stores/{name}/upload")
    public UiPage upload(@PathVariable String name, @RequestParam("vs-upload") List<MultipartFile> files) {
        return onStore(name, () -> uploaded(name, files));
    }

    private UiPage uploaded(String name, List<MultipartFile> files) {
        vectorStoreService.store(name);
        StringBuilder message = new StringBuilder();
        for (var file : files) {
            String fileName = file.getOriginalFilename() == null ? "upload.bin" : file.getOriginalFilename();
            try (var content = file.getInputStream()) {
                message.append(vectorStoreService.ingestUpload(name, fileName, file.getContentType(), content,
                        currentUsers.require())).append('\n');
            } catch (Exception e) {
                message.append(fileName).append(": failed — ").append(e.getMessage()).append('\n');
            }
        }
        return detail(name, null).opening("entries").saying(message.toString().stripTrailing()).render();
    }

    @PostMapping("/stores/{name}/search")
    public UiPage search(@PathVariable String name, @RequestBody Map<String, Object> raw) {
        return onStore(name, () -> searched(name, new FormBody(raw)));
    }

    private UiPage searched(String name, FormBody body) {
        String query = body.str("query");
        if (query == null || query.isBlank()) {
            return detail(name, null).opening("search").render();
        }
        int topK = Math.max(1, Math.min(body.num("topK", 5), 50));
        double minScore = Math.max(0, Math.min(body.num("minScore", 0), 100)) / 100.0;
        UiNode result;
        try {
            result = new VectorStoreHitsComponent(vectorStoreService.search(name, query, topK, minScore)).render();
        } catch (RuntimeException e) {
            result = VectorStoreHitsComponent.failed(e.getMessage());
        }
        return detail(name, null).opening("search").searched(query, result).render();
    }

    @DeleteMapping("/stores/{name}/files")
    public UiPage deleteFile(@PathVariable String name, @RequestParam("file") String fileId) {
        return onStore(name, () -> {
            vectorStoreService.removeEntry(name, fileId);
            return detail(name, null).opening("search").render();
        });
    }

    @DeleteMapping("/stores/{name}")
    public UiPage deleteStore(@PathVariable String name) {
        return onStore(name, () -> {
            vectorStoreService.deleteStore(name);
            return overview.page("stores");
        });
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
