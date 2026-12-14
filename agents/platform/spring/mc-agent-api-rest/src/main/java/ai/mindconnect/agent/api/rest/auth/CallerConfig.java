package ai.mindconnect.agent.api.rest.auth;

import ai.mindconnect.agent.api.service.auth.CurrentUserResolver;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/**
 * Who calls and what they may reach, for every endpoint: the caller from the host's {@link CurrentUserResolver},
 * asked at each request, and the policy's answers about sessions.
 */
@Configuration
public class CallerConfig {

    @Bean
    CurrentCaller currentCaller(ObjectProvider<CurrentUserResolver> resolver,
                              @Value("${mindconnect.auth.enabled:false}") boolean authEnabled,
                              @Value("${mindconnect.auth.dev-user:mc_user}") String devUser) {
        return new CurrentCaller(Optional.ofNullable(resolver.getIfAvailable()), authEnabled, devUser);
    }

    @Bean
    CallerAccess callerAccess(LocalManagementRuntime runtime) {
        return new CallerAccess(runtime);
    }

    @Bean
    SessionAccess sessionAccess(LocalManagementRuntime runtime, CallerAccess callerAccess) {
        return new SessionAccess(runtime, callerAccess);
    }
}
