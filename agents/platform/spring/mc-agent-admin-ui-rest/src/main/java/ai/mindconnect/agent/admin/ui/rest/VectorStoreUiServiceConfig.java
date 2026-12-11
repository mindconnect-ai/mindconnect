package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.service.StoredFileUiService;
import ai.mindconnect.agent.admin.ui.service.VectorIndexUiService;
import ai.mindconnect.agent.admin.ui.service.VectorStoreOverview;
import ai.mindconnect.agent.admin.ui.service.VectorStoreTemplateUiService;
import ai.mindconnect.agent.admin.ui.service.VectorStoreUiService;
import ai.mindconnect.agent.api.rest.auth.CurrentUsers;
import ai.mindconnect.agent.api.rest.service.FileUsageService;
import ai.mindconnect.agent.api.rest.service.VectorStoreContents;
import ai.mindconnect.agent.api.rest.service.VectorStoreRestService;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Makes the UI services of the vector stores screen — stores, templates, indexes, files — and their overview. */
@Configuration
public class VectorStoreUiServiceConfig {

    /** Asks for the caller where it is needed: a signed-out caller is refused with 401 there. */
    @Bean
    VectorStoreOverview vectorStoreOverview(VectorStoreRestService vectorStoreService, VectorStoreContents contents,
                                            FileUsageService fileUsage, FileStore fileStore,
                                            CurrentUsers currentUsers) {
        return new VectorStoreOverview(vectorStoreService, contents, fileUsage, fileStore, currentUsers::require);
    }

    @Bean
    VectorStoreUiService vectorStoreUiService(VectorStoreRestService vectorStoreService, VectorStoreContents contents,
                                              CurrentUsers currentUsers, VectorStoreOverview overview) {
        return new VectorStoreUiService(vectorStoreService, contents, currentUsers::require, overview);
    }

    @Bean
    VectorStoreTemplateUiService vectorStoreTemplateUiService(VectorStoreRestService vectorStoreService,
                                                              LlmConfigService llmConfigService,
                                                              VectorStoreOverview overview) {
        return new VectorStoreTemplateUiService(vectorStoreService, llmConfigService, overview);
    }

    @Bean
    VectorIndexUiService vectorIndexUiService(VectorStoreRestService vectorStoreService, VectorStoreOverview overview) {
        return new VectorIndexUiService(vectorStoreService, overview);
    }

    @Bean
    StoredFileUiService storedFileUiService(FileStore fileStore, FileUsageService fileUsage,
                                            VectorStoreOverview overview) {
        return new StoredFileUiService(fileStore, fileUsage, overview);
    }
}
