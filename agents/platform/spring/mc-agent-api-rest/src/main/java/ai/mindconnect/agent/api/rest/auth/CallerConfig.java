package ai.mindconnect.agent.api.rest.auth;

import ai.mindconnect.agent.api.service.auth.CurrentUserResolver;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/**
 * Who calls, for every endpoint: the caller from the host's {@link CurrentUserResolver}, asked at each request. What
 * the caller may reach the runtime answers, for whoever the request filter bound on the thread.
 */
@Configuration
public class CallerConfig {

    @Bean
    CurrentCaller currentCaller(ObjectProvider<CurrentUserResolver> resolver,
                              @Value("${mindconnect.auth.enabled:false}") boolean authEnabled,
                              @Value("${mindconnect.auth.dev-user:mc_user}") String devUser) {
        return new CurrentCaller(Optional.ofNullable(resolver.getIfAvailable()), authEnabled, devUser);
    }
}
