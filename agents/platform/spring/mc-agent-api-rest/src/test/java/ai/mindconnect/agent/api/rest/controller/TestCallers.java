package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.auth.CurrentUserResolver;
import ai.mindconnect.agent.api.rest.auth.CurrentUserWebConfig;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The authenticated caller of standalone MockMvc requests, switchable between
 * requests — what the host's security layer establishes in the running app.
 */
class TestCallers {

    private final AtomicReference<UserId> current = new AtomicReference<>();

    void actAs(String user) {
        current.set(UserId.of(user));
    }

    /** The {@code @CurrentUser} resolver, answering with whoever {@link #actAs} named last. */
    HandlerMethodArgumentResolver resolver() {
        CurrentUserResolver resolver = () -> Optional.ofNullable(current.get());
        return new CurrentUserWebConfig.Resolver(new CurrentCaller(() -> Optional.of(resolver), true, "dev"));
    }
}
