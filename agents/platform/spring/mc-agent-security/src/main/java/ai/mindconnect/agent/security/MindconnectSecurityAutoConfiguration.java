package ai.mindconnect.agent.security;

import ai.mindconnect.agent.api.rest.controller.ApiVersionController;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.starter.session.setting.ConditionalOnUserStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.user.port.in.ApiTokenService;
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
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.time.Clock;
import java.util.List;

/**
 * The parts apps compose their security from: the record of who signed in ({@link UserRecorder}),
 * the caller's user name ({@link SecurityCurrentUserResolver}) and {@link ApiAuthentication}, on the runtime's
 * users and API tokens. There where the persistence starter keeps the users ({@link ConditionalOnUserStore}).
 * Filter chains are each app's, since which paths take a browser login, a bearer token or nothing is
 * the app's decision — all but the version's, which is open on every host ({@link #apiVersionFilterChain}).
 *
 * <pre>
 * mindconnect:
 *   auth:
 *     jwt:
 *       issuer-uri: https://auth.example.com/realms/mindconnect   # KC_ISSUER_URI
 *       audiences: mc-api                                          # optional
 * </pre>
 */
@AutoConfiguration(afterName = "ai.mindconnect.shell.starter.ShellSecurityAutoConfiguration")
@ConditionalOnClass(HttpSecurity.class)
@ConditionalOnUserStore
public class MindconnectSecurityAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    UserRecorder userRecorder(LocalManagementRuntime runtime) {
        return new UserRecorder(runtime.userService(), Clock.systemUTC());
    }

    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    JwtDecoder mindconnectJwtDecoder(@Value("${mindconnect.auth.jwt.issuer-uri:}") String issuerUri,
                                     @Value("${mindconnect.auth.jwt.audiences:}") List<String> audiences) {
        return ApiAuthentication.jwtDecoder(issuerUri, audiences);
    }

    @Bean
    @ConditionalOnMissingBean
    ApiAuthentication apiAuthentication(LocalManagementRuntime runtime, UserRecorder recorder, JwtDecoder jwtDecoder,
                                        JsonMapperFactory json) {
        return new ApiAuthentication(runtime.get(ApiTokenService.class), recorder, jwtDecoder, json);
    }

    /** {@code GET /api/version}, the one request {@link #apiVersionFilterChain} takes. */
    static final RequestMatcher API_VERSION =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, ApiVersionController.PATH);

    /**
     * {@code GET /api/version} for anybody, on every host: a filter chain of its own for that one request, ahead of
     * the app's chains, so no app has to list it and none can forget it. No sign-in is asked for and none is read —
     * a stale token does not turn the answer into a 401 —, no session is made, no cookie set. Every other method and
     * path, {@code /api/version/…} too, stays with the app's chains; a cross-origin call is answered as the REST
     * API's own CORS mapping says.
     *
     * <p>Only beside a chain that is there already: a chain here alone would take the place of Spring Boot's
     * default chain, which guards everything of a host that brings none. The app shell's chains come from an
     * auto-configuration, which therefore runs before this one.
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    @ConditionalOnBean(SecurityFilterChain.class)
    SecurityFilterChain apiVersionFilterChain(HttpSecurity http) throws Exception {
        return http
                .securityMatcher(API_VERSION)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .build();
    }

    /**
     * The groups of the caller's token ({@link TokenGroupClaim}), which the request's scope carries as access
     * groups, where {@code mindconnect.access.token-groups-claim} names the claim that lists them — off
     * otherwise.
     */
    @Bean
    @ConditionalOnProperty(name = "mindconnect.access.token-groups-claim")
    @ConditionalOnMissingBean
    TokenGroupClaim tokenGroupClaim(@Value("${mindconnect.access.token-groups-claim}") String claim) {
        return new TokenGroupClaim(claim.strip());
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
}
