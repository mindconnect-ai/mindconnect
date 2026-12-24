package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.ui.vectorstore.StoredFileUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorIndexUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreOverviewLoader;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreTemplateUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreUiService;
import ai.mindconnect.agent.admin.vectorstore.FileUsageService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContents;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.vectorstore.VectorStoreEditingService;
import ai.mindconnect.common.Facade;
import ai.mindconnect.filestore.port.out.FileStore;

import java.util.List;

/** Admin UI, vector stores part: the stores, their indexes and templates, and the stored files. */
@Facade
public final class VectorStoreAdminUi {

    static final List<Class<?>> REQUIRED_SERVICES = List.of(VectorStoreEditingService.class, FileStore.class);

    private final VectorStoreUiService vectorStoreUiService;
    private final VectorIndexUiService vectorIndexUiService;
    private final VectorStoreTemplateUiService vectorStoreTemplateUiService;
    private final StoredFileUiService storedFileUiService;

    public VectorStoreAdminUi(AdminUiInput input) {
        LocalManagementRuntime runtime = input.runtime();
        VectorStoreEditingService editing = runtime.get(VectorStoreEditingService.class);
        FileUsageService fileUsage = new FileUsageService(runtime);

        VectorStoreContents contents = new VectorStoreContents(runtime);
        this.vectorStoreUiService = new VectorStoreUiService(editing, contents,
                new VectorStoreOverviewLoader(editing, contents, fileUsage, runtime), runtime);
        this.vectorIndexUiService = new VectorIndexUiService(editing, runtime, vectorStoreUiService);
        this.vectorStoreTemplateUiService = new VectorStoreTemplateUiService(runtime,
                input.llmConfigService(), vectorStoreUiService);
        this.storedFileUiService = new StoredFileUiService(runtime.get(FileStore.class), fileUsage,
                vectorStoreUiService);
    }

    public List<Object> endpoints() {
        return List.of(vectorStoreUiService, vectorIndexUiService, vectorStoreTemplateUiService, storedFileUiService);
    }

    public VectorStoreUiService vectorStoreUiService() {
        return vectorStoreUiService;
    }

    public VectorIndexUiService vectorIndexUiService() {
        return vectorIndexUiService;
    }

    public VectorStoreTemplateUiService vectorStoreTemplateUiService() {
        return vectorStoreTemplateUiService;
    }

    public StoredFileUiService storedFileUiService() {
        return storedFileUiService;
    }
}
