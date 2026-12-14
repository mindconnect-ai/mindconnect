package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.ui.vectorstore.StoredFileUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorIndexUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreTemplateUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreUiService;
import ai.mindconnect.agent.admin.vectorstore.FileUsageService;
import ai.mindconnect.agent.admin.vectorstore.VectorStoreContents;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreEditingService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.common.Facade;
import ai.mindconnect.filestore.port.out.FileStore;

/** Admin UI, vector stores part: the stores, their indexes and templates, and the stored files. */
@Facade
public final class VectorStoreAdminUi {

    private final VectorStoreUiService vectorStoreUiService;
    private final VectorIndexUiService vectorIndexUiService;
    private final VectorStoreTemplateUiService vectorStoreTemplateUiService;
    private final StoredFileUiService storedFileUiService;

    public VectorStoreAdminUi(AdminUiInput input) {
        ManagementRuntime runtime = input.runtime();
        VectorStoreEditingService editing = new VectorStoreEditingService(runtime);
        FileUsageService fileUsage = new FileUsageService(runtime);

        this.vectorStoreUiService = new VectorStoreUiService(editing, new VectorStoreContentService(runtime),
                input.vectorStoreIngestionService(), new VectorStoreContents(runtime), fileUsage, runtime,
                input.currentCaller());
        this.vectorIndexUiService = new VectorIndexUiService(editing, runtime, vectorStoreUiService);
        this.vectorStoreTemplateUiService = new VectorStoreTemplateUiService(editing, runtime,
                input.llmConfigService(), vectorStoreUiService);
        this.storedFileUiService = new StoredFileUiService(runtime.get(FileStore.class), fileUsage,
                vectorStoreUiService);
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
