package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.admin.config.InfrastructureConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/**
 * The admin UI. The agent runtime comes from {@code mc-agent-starter-session};
 * what is left here is the UI's own.
 */
@SpringBootApplication
@Import(InfrastructureConfig.class)
@Slf4j
public class AdminUiApplication {

    public static void main(String[] args) {
        SpringApplication.run(AdminUiApplication.class, args);
    }
}
