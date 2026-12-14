package ai.mindconnect.agent.api.rest.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import ai.mindconnect.agent.api.service.session.attachment.SessionFileCleanup;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.plugin.Plugin;

/** Deleting a session takes what its attachments left behind with it ({@link SessionFileCleanup}). */
@Configuration
public class SessionFileCleanupConfig {

    /** The service is looked up at the delete: it needs the registry this plugin is installed into. */
    @Bean
    Plugin sessionFileCleanupPlugin(ObjectProvider<SessionFileCleanup> cleanup) {
        return Plugin.of("session-file-cleanup", into -> into.contribute(SessionCleanup.class,
                session -> cleanup.ifAvailable(files -> files.deleted(session))));
    }
}
