package ai.mindconnect.agent.api.rest.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import ai.mindconnect.agent.api.service.session.RunningTurnApiService;
import ai.mindconnect.agent.api.service.session.SessionApiService;
import ai.mindconnect.agent.api.service.session.SessionDirectoryApiService;
import ai.mindconnect.agent.api.service.session.SessionFileApiService;
import ai.mindconnect.agent.api.service.transcription.TranscriptionApiService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.filestore.port.out.FileStore;

/**
 * Makes the services behind the session, session file and transcription endpoints of the REST API, each acting for
 * whoever the request filter bound on the thread.
 */
@Configuration
public class SessionServiceConfig {

    @Bean
    SessionApiService sessionApiService(LocalManagementRuntime runtime, FileStore fileStore) {
        return new SessionApiService(runtime, runtime.scopeSupplier(), fileStore);
    }

    @Bean
    RunningTurnApiService runningTurnApiService(ManagementRuntime runtime) {
        return new RunningTurnApiService(runtime);
    }

    @Bean
    SessionDirectoryApiService sessionDirectoryApiService(ManagementRuntime runtime) {
        return new SessionDirectoryApiService(runtime);
    }

    @Bean
    SessionFileApiService sessionFileApiService(ManagementRuntime runtime) {
        return new SessionFileApiService(runtime);
    }

    @Bean
    TranscriptionApiService transcriptionApiService(ManagementRuntime runtime) {
        return new TranscriptionApiService(runtime);
    }
}
