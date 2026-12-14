package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.session.SessionFileUiService;
import ai.mindconnect.agent.admin.ui.session.SessionTraceUiService;
import ai.mindconnect.agent.admin.ui.session.SessionUiService;
import ai.mindconnect.agent.admin.ui.session.SessionUsageUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.StoredFileUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorIndexUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreTemplateUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreUiService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Admin UI: hands the session and vector store screens of the {@link AdminUi} to Spring. */
@Configuration(proxyBeanMethods = false)
public class AdminUiSessionServiceConfig {

    @Bean
    SessionUiService sessionUiService(AdminUi adminUi) {
        return adminUi.sessionAdminUi().sessionUiService();
    }

    @Bean
    SessionTraceUiService sessionTraceUiService(AdminUi adminUi) {
        return adminUi.sessionAdminUi().sessionTraceUiService();
    }

    @Bean
    SessionUsageUiService sessionUsageUiService(AdminUi adminUi) {
        return adminUi.sessionAdminUi().sessionUsageUiService();
    }

    @Bean
    SessionFileUiService sessionFileUiService(AdminUi adminUi) {
        return adminUi.sessionAdminUi().sessionFileUiService();
    }

    @Bean
    VectorStoreUiService vectorStoreUiService(AdminUi adminUi) {
        return adminUi.vectorStoreAdminUi().vectorStoreUiService();
    }

    @Bean
    VectorIndexUiService vectorIndexUiService(AdminUi adminUi) {
        return adminUi.vectorStoreAdminUi().vectorIndexUiService();
    }

    @Bean
    VectorStoreTemplateUiService vectorStoreTemplateUiService(AdminUi adminUi) {
        return adminUi.vectorStoreAdminUi().vectorStoreTemplateUiService();
    }

    @Bean
    StoredFileUiService storedFileUiService(AdminUi adminUi) {
        return adminUi.vectorStoreAdminUi().storedFileUiService();
    }
}
