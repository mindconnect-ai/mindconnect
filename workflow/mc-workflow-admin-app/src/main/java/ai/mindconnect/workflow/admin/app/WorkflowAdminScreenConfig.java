package ai.mindconnect.workflow.admin.app;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import ai.mindconnect.workflow.admin.ui.WorkflowAdminUi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Mounts the workflow screens on the app's router and wraps every full page they answer with the app's
 * {@link WorkflowAdminLayout}, so the screens stay chrome-free; patches pass through.
 */
@Configuration(proxyBeanMethods = false)
public class WorkflowAdminScreenConfig {

    @Bean
    UiRouterCustomizer workflowAdminScreens(WorkflowAdminUi workflowAdminUi,
                                            @Value("${mindconnect.workflow-admin.user:default-user}") String userName) {
        WorkflowAdminLayout layout = new WorkflowAdminLayout(userName);
        return router -> workflowAdminUi.mountOn(router, (request, next) -> {
            UiResponse response = next.handle(request);
            return response instanceof UiResponse.Page page ? UiResponse.page(layout.withLayout(page.page())) : response;
        });
    }
}
