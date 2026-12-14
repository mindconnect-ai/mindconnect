package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUserWebConfig;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.api.service.auth.CurrentUserResolver;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The signed-in caller of standalone MockMvc requests, switchable between requests, and the scope each request
 * works in: what the host's security layer and scope binding establish in the running app.
 */
class TestCallers {

    private final AtomicReference<UserId> current = new AtomicReference<>();

    void actAs(String user) {
        current.set(user == null ? null : UserId.of(user));
    }

    CurrentCaller currentCaller() {
        CurrentUserResolver resolver = () -> Optional.ofNullable(current.get());
        return new CurrentCaller(Optional.of(resolver), true, "dev");
    }

    HandlerMethodArgumentResolver resolver() {
        return new CurrentUserWebConfig.Resolver(currentCaller());
    }

    HandlerInterceptor signedIn() {
        return new CurrentUserWebConfig.SignedIn(currentCaller());
    }

    OncePerRequestFilter binding(ScopeSupplier scope, Namespace namespace) {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws ServletException, IOException {
                try {
                    scope.callIn(Scope.of(namespace, current.get()), () -> {
                        chain.doFilter(request, response);
                        return null;
                    });
                } catch (ServletException | IOException | RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new ServletException(e);
                }
            }

            @Override
            protected boolean shouldNotFilterAsyncDispatch() {
                return false;
            }
        };
    }
}
