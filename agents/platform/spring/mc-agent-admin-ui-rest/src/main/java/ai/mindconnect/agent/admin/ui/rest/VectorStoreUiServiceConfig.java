package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.vectorstore.StoredFileUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorIndexUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreTemplateUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreUiService;
import ai.mindconnect.agent.api.service.auth.CurrentUsers;
import ai.mindconnect.agent.api.service.FileUsageService;
import ai.mindconnect.agent.api.service.VectorStoreContents;
import ai.mindconnect.agent.api.service.VectorStoreManagementService;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Makes the UI services of the vector stores screen — stores, templates, indexes, files. */
@Configuration
public class VectorStoreUiServiceConfig {

    @Bean
    VectorStoreUiService vectorStoreUiService(VectorStoreManagementService vectorStoreService, VectorStoreContents contents,
                                              FileUsageService fileUsage, FileStore fileStore,
                                              CurrentUsers currentUsers) {
        return new VectorStoreUiService(vectorStoreService, contents, fileUsage, fileStore, currentUsers::require);
    }

    @Bean
    VectorStoreTemplateUiService vectorStoreTemplateUiService(VectorStoreManagementService vectorStoreService,
                                                              LlmConfigService llmConfigService,
                                                              VectorStoreUiService overview) {
        return new VectorStoreTemplateUiService(vectorStoreService, llmConfigService, overview);
    }

    @Bean
    VectorIndexUiService vectorIndexUiService(VectorStoreManagementService vectorStoreService,
                                              VectorStoreUiService overview) {
        return new VectorIndexUiService(vectorStoreService, overview);
    }

    @Bean
    StoredFileUiService storedFileUiService(FileStore fileStore, FileUsageService fileUsage,
                                            VectorStoreUiService overview) {
        return new StoredFileUiService(fileStore, fileUsage, overview);
    }
}
