package ai.mindconnect.agent.security;

import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import ai.mindconnect.agent.starter.session.export.RegistryExport;
import ai.mindconnect.agent.starter.session.export.RegistryExportRegistrar;
import ai.mindconnect.agentrest.auth.CurrentUserResolver;
import ai.mindconnect.agent.tool.port.out.Connections;
import ai.mindconnect.agent.tool.port.out.UserToolSource;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.user.port.in.UserToolService;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.user.port.out.ApiTokenRepository;
import ai.mindconnect.user.port.out.UserRepository;
import ai.mindconnect.user.port.in.ApiTokenService;
import ai.mindconnect.user.port.in.NotificationService;
import ai.mindconnect.user.port.in.UserService;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.util.List;

/**
 * The parts the apps compose their security from: the token and notification
 * services over the persistence starter's repositories — the users themselves,
 * their service and their time zones come from the runtime's users plugin,
 * which the persistence starter installs — the caller resolver
 * for the REST layer, and {@link ApiAuthentication}. Filter chains are not
 * defined here — which paths take a browser login, a bearer token or nothing
 * is each app's decision.
 *
 * <pre>
 * mindconnect:
 *   auth:
 *     jwt:
 *       issuer-uri: https://auth.example.com/realms/mindconnect   # KC_ISSUER_URI
 *       audiences: mc-api                                          # optional
 * </pre>
 */
@AutoConfiguration(afterName = {
        "ai.mindconnect.agent.starter.file.FilePersistenceAutoConfiguration",
        "ai.mindconnect.agent.starter.postgres.PostgresPersistenceConfig"})
@ConditionalOnClass(HttpSecurity.class)
@ConditionalOnBean({UserRepository.class, ApiTokenRepository.class})
@Import(MindconnectSecurityAutoConfiguration.Exports.class)
public class MindconnectSecurityAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    UserRecorder userRecorder(UserService userService) {
        return new UserRecorder(userService);
    }

    @Bean
    @ConditionalOnMissingBean(CurrentUserResolver.class)
    CurrentUserResolver currentUserResolver() {
        return new SecurityCurrentUserResolver();
    }

    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    JwtDecoder mindconnectJwtDecoder(@Value("${mindconnect.auth.jwt.issuer-uri:}") String issuerUri,
                                     @Value("${mindconnect.auth.jwt.audiences:}") List<String> audiences) {
        return ApiAuthentication.jwtDecoder(issuerUri, audiences);
    }

    @Bean
    @ConditionalOnMissingBean
    ApiAuthentication apiAuthentication(ApiTokenService tokens, UserRecorder recorder, JwtDecoder jwtDecoder,
                                        JsonMapperFactory json) {
        return new ApiAuthentication(tokens, recorder, jwtDecoder, json);
    }

    /**
     * With authentication on, the OpenAPI description declares the bearer
     * scheme, so Swagger UI offers <b>Authorize</b> and "Try it out" sends the
     * token — the API does not take the browser session Swagger UI runs in.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springdoc.core.customizers.OpenApiCustomizer")
    @ConditionalOnProperty(name = "mindconnect.auth.enabled", havingValue = "true")
    static class BearerOpenApi {

        static final String SCHEME = "bearer";

        @Bean
        OpenApiCustomizer mindconnectBearerOpenApi() {
            return openApi -> openApi
                    .schemaRequirement(SCHEME, new SecurityScheme()
                            .type(SecurityScheme.Type.HTTP)
                            .scheme("bearer")
                            .description("A personal API token (mct_…, created on the profile page) "
                                    + "or an access token of the identity provider"))
                    .addSecurityItem(new SecurityRequirement().addList(SCHEME));
        }
    }

    /**
     * The services keyed by person the screens and the API work with, each the runtime's — the users'
     * and the credentials' plugins make them; the persistence starters lift the rest, the classes
     * without a port among them. {@link Connections} is the port the tools look an account
     * up through, renewing a token on the way; its bean is not called {@code toolConnections}: the
     * Admin UI has a {@code ToolConnections} service of its own.
     */
    static final class Exports extends RegistryExportRegistrar {

        @Override
        protected List<RegistryExport> exports(Environment environment) {
            return List.of(
                    RegistryExport.of("apiTokenService", ApiTokenService.class).unlessPresent(),
                    RegistryExport.of("notificationService", NotificationService.class).unlessPresent(),
                    RegistryExport.of("userToolService", UserToolService.class).unlessPresent(),
                    RegistryExport.of("userToolSource", UserToolSource.class).unlessPresent(),
                    RegistryExport.of("connectionService", ConnectionService.class).unlessPresent(),
                    RegistryExport.of("connectionLookup", Connections.class).unlessPresent());
        }
    }
}
