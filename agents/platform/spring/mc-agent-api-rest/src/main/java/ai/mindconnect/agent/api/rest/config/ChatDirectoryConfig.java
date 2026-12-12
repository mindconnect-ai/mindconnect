package ai.mindconnect.agent.api.rest.config;

import ai.mindconnect.agent.api.service.SessionDirectoryChange;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Changing a chat's directories, for the REST API and the chat UI alike. */
@Configuration(proxyBeanMethods = false)
public class ChatDirectoryConfig {

    @Bean
    SessionDirectoryChange sessionDirectoryChange(WorkingDirPolicy workingDirPolicy, PluginRegistry registry) {
        return new SessionDirectoryChange(workingDirPolicy, registry);
    }
}
