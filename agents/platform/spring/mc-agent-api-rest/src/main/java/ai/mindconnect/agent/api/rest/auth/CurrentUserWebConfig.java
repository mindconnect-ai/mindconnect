package ai.mindconnect.agent.api.rest.auth;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.List;

/**
 * The REST API's one signed-in requirement: an endpoint of this module answers a request without a caller with 401
 * before it runs, since without the access plugin the runtime checks nothing. The caller is the user of the scope the
 * request filter bound from the sign-in ({@link ScopeSupplier}); with authentication off that is the dev user the
 * app's {@code DevUserFilter} signs in. Also resolves {@link CurrentUser} parameters and keeps them out of the OpenAPI
 * description.
 */
@Configuration
public class CurrentUserWebConfig implements WebMvcConfigurer {

    static {
        SpringDocUtils.getConfig().addAnnotationsToIgnore(CurrentUser.class);
    }

    private final ScopeSupplier scope;

    public CurrentUserWebConfig(ScopeSupplier scope) {
        this.scope = scope;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SignedIn(scope));
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new Resolver(scope));
    }

    /**
     * The user of the current scope, or the {@code 401} of the request as a {@link ResponseStatusException}: what
     * every Spring endpoint that asks for the caller answers, whatever advice it has.
     */
    public static UserId requireCaller(ScopeSupplier scope) {
        return scope.get().userIfAny().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    /** Public for standalone MockMvc setups, which register argument resolvers by hand. */
    public static class Resolver implements HandlerMethodArgumentResolver {

        private final ScopeSupplier scope;

        public Resolver(ScopeSupplier scope) {
            this.scope = scope;
        }

        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return parameter.hasParameterAnnotation(CurrentUser.class)
                    && UserId.class.equals(parameter.getParameterType());
        }

        @Override
        public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                      NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
            return requireCaller(scope);
        }
    }

    public static class SignedIn implements HandlerInterceptor {

        private static final String API_PACKAGE = "ai.mindconnect.agent.api.rest";

        private final ScopeSupplier scope;

        public SignedIn(ScopeSupplier scope) {
            this.scope = scope;
        }

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            if (handler instanceof HandlerMethod method
                    && method.getBeanType().getPackageName().startsWith(API_PACKAGE)) {
                requireCaller(scope);
            }
            return true;
        }
    }
}
