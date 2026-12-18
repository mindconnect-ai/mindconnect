package ai.mindconnect.workflow.admin.app;

import java.util.List;

import ai.mindconnect.jackson.JsonMapperFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/** Standalone workflow admin: SPA mode only, no authentication. */
@SpringBootApplication
public class WorkflowAdminApplication {
    public static void main(String[] args) {
        SpringApplication.run(WorkflowAdminApplication.class, args);
    }

    /** The standalone admin brings no Jackson modules of its own. */
    @Bean
    JsonMapperFactory jsonMapperFactory() {
        return new JsonMapperFactory(List.of());
    }
}
