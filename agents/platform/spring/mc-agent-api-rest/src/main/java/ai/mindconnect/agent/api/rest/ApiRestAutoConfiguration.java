package ai.mindconnect.agent.api.rest;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.context.annotation.FilterType;
import org.springframework.format.FormatterRegistry;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.StringSchema;

import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.rest.auth.RequestCaller;
import ai.mindconnect.agent.api.rest.controller.WireJson;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.jackson.TurnMessageJsonModule;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;

/**
 * Brings the REST API up wherever this jar is on the classpath, so a host needs nothing but the dependency: its
 * controllers and advice, the 401 of a request without a caller ({@link RequestCaller}), cross-origin calls
 * ({@code mindconnect.cors.allowed-origins}, every origin by default, the session cookie only for named origins), and
 * how it writes the runtime's types: a message and its parts as a session file keeps them, a path as the plain path,
 * an enum value in lower snake case ({@link WireJson}).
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
                        "A message as a session file keeps it: id, turnId, type, content, toolCalls, metadata"))
                .replaceWithSchema(ContentPart.class, new ObjectSchema().description(
                        "A part of a message, named by its kind: {kind: text, text} or {kind: image, source, detail} …"))
                .replaceWithSchema(Path.class, new StringSchema());
    }

    private final ScopeSupplier scope;
    private final List<String> allowedOrigins;

    public ApiRestAutoConfiguration(ScopeSupplier scope,
                                    @Value("${mindconnect.cors.allowed-origins:*}") String allowedOrigins) {
        this.scope = scope;
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
    }

    @Bean
    public static JsonMapperCustomizer apiJsonMapperCustomizer() {
        return mapper -> mapper.addModule(new TurnMessageJsonModule()).addModule(pathsAsText());
    }

    /** Every JSON body of the application is written as {@link WireJson} writes it. */
    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        converters.replaceAll(converter -> converter instanceof MappingJackson2HttpMessageConverter json
                ? new MappingJackson2HttpMessageConverter(WireJson.of(json.getObjectMapper())) : converter);
    }

    /** A parameter names an enum value as a body does: {@code indexing=search_index}, in either case. */
    @Override
    public void addFormatters(FormatterRegistry registry) {
        ApplicationConversionService.addApplicationConverters(registry);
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

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        List<String> origins = allowedOrigins.isEmpty() ? List.of("*") : allowedOrigins;
        boolean anyOrigin = origins.contains("*");
        registry.addMapping("/**")
                .allowedOriginPatterns(origins.toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(!anyOrigin)
                .maxAge(3600);
    }
}
