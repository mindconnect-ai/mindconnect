package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.admin.ui.page.VectorStoreOverviewPage;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.FileUsageService;
import ai.mindconnect.agent.api.service.VectorStoreContents;
import ai.mindconnect.agent.api.service.VectorStoreManagementService;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;

import java.util.List;
import java.util.function.Supplier;

/**
 * Builds the vector stores overview for the signed-in user. Every action on
 * a template, an index, a store or a file answers with it, so the four
 * services share this one place that gathers what it shows.
 */
public class VectorStoreOverview {

    private final VectorStoreManagementService vectorStoreService;
    private final VectorStoreContents contents;
    private final FileUsageService fileUsage;
    private final FileStore fileStore;
    /** Who is asking; refuses a signed-out caller, which the host answers with 401. */
    private final Supplier<UserId> caller;

    public VectorStoreOverview(VectorStoreManagementService vectorStoreService, VectorStoreContents contents,
                               FileUsageService fileUsage, FileStore fileStore, Supplier<UserId> caller) {
        this.vectorStoreService = vectorStoreService;
        this.contents = contents;
        this.fileUsage = fileUsage;
        this.fileStore = fileStore;
        this.caller = caller;
    }

    /** The overview as tabs; {@code tab} picks which one opens (after an action, the one it happened in). */
    public UiPage page(String tab) {
        List<VectorStoreTemplate> templates = vectorStoreService.templates();
        UserId asking = caller.get();
        // The stores the caller may read: another user's chat upload store is not among them.
        var stores = contents.summaries();
        // What the Files API gives the caller by id: their own files and those
        // stored before creators were recorded — nobody else's names and ids.
        var usages = fileUsage.of(asking);
        var files = fileStore.list().stream().filter(file -> file.readableBy(asking.value())).toList();
        List<IndexView> indexes = List.of();
        String indexesUnavailable = null;
        try {
            indexes = vectorStoreService.indexes();
        } catch (RuntimeException e) {
            indexesUnavailable = e.getMessage();
        }
        return new VectorStoreOverviewPage(templates, indexes, indexesUnavailable, stores, files, usages, tab)
                .render();
    }
}
