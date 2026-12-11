package ai.mindconnect.agent.api.rest.service;

import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.plugin.Plugin;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Deleting a session takes what its attachments left behind with it ({@link SessionFileService#deleted}). */
@Configuration
public class SessionFileCleanupConfig {

    /** The service is looked up at the delete: it needs the registry this plugin is installed into. */
    @Bean
    Plugin sessionFileCleanup(ObjectProvider<SessionFileService> files) {
        return Plugin.of("session-file-cleanup", into -> into.contribute(SessionCleanup.class,
                session -> files.ifAvailable(service -> service.deleted(session.id(), session.userId()))));
    }
}
