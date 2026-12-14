package ai.mindconnect.agent.admin.ui.vectorstore;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.vectorstore.FileUsageService;
import ai.mindconnect.agent.admin.vectorstore.VectorStoreContents;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.vectorstore.VectorStoreEditingService;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/** Vector stores screen: loads the overview's templates, indexes, stores and the signed-in user's files. */
public class VectorStoreOverviewLoader {

    private final VectorStoreEditingService editing;
    private final VectorStoreContents contents;
    private final FileUsageService fileUsage;
    private final LocalManagementRuntime runtime;

    public VectorStoreOverviewLoader(VectorStoreEditingService editing, VectorStoreContents contents,
                                     FileUsageService fileUsage, LocalManagementRuntime runtime) {
        this.editing = editing;
        this.contents = contents;
        this.fileUsage = fileUsage;
        this.runtime = runtime;
    }

    public UiPage page(String openTab) {
        if (runtime.find(VectorStoreService.class).isEmpty()) {
            return VectorStoreOverviewPage.notInstalled();
        }
        Optional<UserId> asking = runtime.scopeSupplier().get().userIfAny();
        var readableFiles = asking.isEmpty() ? List.<StoredFile>of() : runtime.get(FileStore.class).list().stream()
                .filter(file -> file.readableBy(asking.get().value())).toList();
        List<IndexView> indexes = List.of();
        String indexesUnavailable = null;
        try {
            indexes = editing.findIndexes();
        } catch (RuntimeException e) {
            indexesUnavailable = e.getMessage();
        }
        return new VectorStoreOverviewPage(runtime.get(VectorStoreService.class).findTemplates(), indexes,
                indexesUnavailable, contents.summaries(), readableFiles,
                asking.map(fileUsage::of).orElseGet(FileUsageService.FileUsage::none), openTab).render();
    }
}
