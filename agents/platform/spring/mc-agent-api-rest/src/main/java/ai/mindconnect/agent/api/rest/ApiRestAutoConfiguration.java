package ai.mindconnect.agent.api.rest;

import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.StringSchema;

import ai.mindconnect.agent.api.service.task.UserTaskService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.rest.auth.RequestCaller;
import ai.mindconnect.agent.api.rest.controller.ApiErrorResolver;
import ai.mindconnect.agent.api.rest.controller.ApiVersionController;
import ai.mindconnect.agent.api.rest.controller.WireJson;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.jackson.TurnMessageJsonModule;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;

/**
 * Brings the REST API up wherever this jar is on the classpath, so a host needs nothing but the dependency: its
 * controllers and advice, the 401 of a request without a caller ({@link RequestCaller}), cross-origin calls
 * ({@code mindconnect.cors.allowed-origins}, none by default, the session cookie only for named origins), and
 * how it writes the runtime's types: a message and its parts as a session file keeps them, a path as the plain path,
 * an enum value in lower snake case ({@link WireJson}) — in the bodies of its own controllers alone.
 */
@AutoConfiguration
@ConditionalOnWebApplication
@ComponentScan(basePackages = "ai.mindconnect.agent.api.rest",
        excludeFilters = @ComponentScan.Filter(type = FilterType.CUSTOM, classes = AutoConfigurationExcludeFilter.class))
public class ApiRestAutoConfiguration implements WebMvcConfigurer {

    static {
        SpringDocUtils.getConfig()
                .addAnnotationsToIgnore(CurrentUser.class)
                .replaceWithSchema(TurnMessage.class, new ObjectSchema().description(
                        "A message: id, turnId, type (user, assistant, tool_call, tool_dispatched, tool_result, "
                                + "interruption), content, toolCalls, metadata"))
                .replaceWithSchema(ContentPart.class, new ObjectSchema().description(
                        "A part of a message, named by its kind: {kind: text, text} or {kind: image, source, detail} …"))
                .replaceWithSchema(Path.class, new StringSchema());
    }

    private final ScopeSupplier scope;
    private final List<String> allowedOrigins;
    private final ObjectProvider<ObjectMapper> runtimeJson;

    public ApiRestAutoConfiguration(ScopeSupplier scope,
                                    @Value("${mindconnect.cors.allowed-origins:}") String allowedOrigins,
                                    @Qualifier(SessionAutoConfiguration.OBJECT_MAPPER) ObjectProvider<ObjectMapper> runtimeJson) {
        this.scope = scope;
        this.runtimeJson = runtimeJson;
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
    }

    /** One per runtime: it listens to the task queue, and the task endpoints and the user stream share it. */
    @Bean
    public UserTaskService userTaskService(ManagementRuntime runtime) {
        return new UserTaskService(runtime);
    }

    @Bean
    public static JsonMapperCustomizer apiJsonMapperCustomizer() {
        return mapper -> mapper.addModule(new TurnMessageJsonModule()).addModule(pathsAsText());
    }

    /**
     * The REST API's bodies in its wire spelling ({@link WireJson}) over the runtime's mapper, and only its: one
     * more Jackson converter, put before the host's, takes a body while the request is handled by a controller of this starter, and an
     * {@link ApiError} wherever an advice of this starter answers with one (an upload refused before any controller
     * is chosen). Every other body of the host — its own controllers, the workflow API, the UIs — is the host's
     * converter's, as before the starter was added.
     */
    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        for (int i = 0; i < converters.size(); i++) {
            if (converters.get(i) instanceof MappingJackson2HttpMessageConverter) {
                converters.add(i, new ApiBodies(WireJson.of(runtimeJson.getObject())));
                return;
            }
        }
    }

    /** The Jackson converter of the REST API's own bodies: see {@link #extendMessageConverters}. */
    private static final class ApiBodies extends MappingJackson2HttpMessageConverter {

        ApiBodies(ObjectMapper wire) {
            super(wire);
        }

        private static boolean ours(Class<?> body) {
            if (body == ApiError.class) return true;
            return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                    && attributes.getRequest().getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE)
                            instanceof HandlerMethod handler
                    && handler.getBeanType().getPackageName().equals(WireJson.class.getPackageName());
        }

        @Override
        public boolean canRead(Class<?> clazz, MediaType mediaType) {
            return ours(clazz) && super.canRead(clazz, mediaType);
        }

        @Override
        public boolean canRead(Type type, Class<?> contextClass, MediaType mediaType) {
            return ours(null) && super.canRead(type, contextClass, mediaType);
        }

        @Override
        public boolean canWrite(Class<?> clazz, MediaType mediaType) {
            return ours(clazz) && super.canWrite(clazz, mediaType);
        }

        @Override
        public boolean canWrite(Type type, Class<?> clazz, MediaType mediaType) {
            return ours(clazz) && super.canWrite(type, clazz, mediaType);
        }
    }

    /**
     * What no advice answered under {@code /api} as {@code {error, code}} ({@link ApiErrorResolver}): after the
     * advices, before Spring's own resolvers, which would hand it to the host's error page.
     */
    @Override
    public void extendHandlerExceptionResolvers(List<HandlerExceptionResolver> resolvers) {
        int advices = 0;
        for (int i = 0; i < resolvers.size(); i++) {
            if (resolvers.get(i) instanceof ExceptionHandlerExceptionResolver) advices = i + 1;
        }
        resolvers.add(advices, new ApiErrorResolver());
    }

    static SimpleModule pathsAsText() {
        return new SimpleModule("mindconnect-api-paths").addSerializer(Path.class, ToStringSerializer.instance);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RequestCaller.SignedIn(scope));
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new RequestCaller.Resolver(scope));
    }

    /**
     * Cross-origin calls only from the origins set: unset, a browser reaches the API from the host's own origin
     * alone. {@link ApiVersionController#PATH} answers every origin, mapped first because the first matching
     * mapping wins: a client asks it before it knows whether it may call anything else.
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping(ApiVersionController.PATH)
                .allowedOriginPatterns("*")
                .allowedMethods("GET")
                .maxAge(3600);
        if (allowedOrigins.isEmpty()) {
            return;
        }
        boolean anyOrigin = allowedOrigins.contains("*");
        registry.addMapping("/**")
                .allowedOriginPatterns(allowedOrigins.toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(!anyOrigin)
                .maxAge(3600);
    }
}
