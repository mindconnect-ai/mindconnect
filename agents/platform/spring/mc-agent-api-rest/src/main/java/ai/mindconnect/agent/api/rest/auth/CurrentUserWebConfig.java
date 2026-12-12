package ai.mindconnect.agent.api.rest.auth;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Resolves {@link CurrentUser} parameters from {@link CurrentCaller}, and keeps
 * them out of the OpenAPI description — a client does not send the caller, it
 * authenticates as the caller.
 */
@Configuration
public class CurrentUserWebConfig implements WebMvcConfigurer {

    static {
        SpringDocUtils.getConfig().addAnnotationsToIgnore(CurrentUser.class);
    }

    private final CurrentCaller currentCaller;

    public CurrentUserWebConfig(CurrentCaller currentCaller) {
        this.currentCaller = currentCaller;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new Resolver(currentCaller));
    }

    /**
     * The authenticated caller, or the {@code 401} of the request as a {@link ResponseStatusException}: what every
     * Spring endpoint that asks for the caller answers, whatever advice it has.
     */
    public static UserId requireCaller(CurrentCaller currentCaller) {
        try {
            return currentCaller.require();
        } catch (RequestRefusedException e) {
            throw new ResponseStatusException(RequestRefusedAdvice.statusOf(e.reason()), e.getMessage());
        }
    }

    /** Public for standalone MockMvc setups, which register argument resolvers by hand. */
    public static class Resolver implements HandlerMethodArgumentResolver {

        private final CurrentCaller currentCaller;

        public Resolver(CurrentCaller currentCaller) {
            this.currentCaller = currentCaller;
        }

        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return parameter.hasParameterAnnotation(CurrentUser.class)
                    && UserId.class.equals(parameter.getParameterType());
        }

        @Override
        public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                      NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
            return requireCaller(currentCaller);
        }
    }
}
