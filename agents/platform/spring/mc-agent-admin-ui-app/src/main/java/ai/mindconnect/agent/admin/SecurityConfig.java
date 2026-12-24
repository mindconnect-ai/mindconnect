package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.security.ApiAuthentication;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.rest.AdminUiConfig;
import ai.mindconnect.agent.admin.ui.rest.web.NamespaceOnboardingFilter;
import ai.mindconnect.agent.security.UserRecorder;
import ai.mindconnect.agent.security.DevUserFilter;
import ai.mindconnect.agent.security.UserRecordingFilter;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.config.Customizer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.DelegatingAuthenticationEntryPoint;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.time.Duration;
import java.util.LinkedHashMap;

/**
 * BFF (Backend-for-Frontend) security configuration: the OIDC flow runs in
 * Spring Security and the browser rides a server-side session with an
 * {@code HttpOnly} cookie, so tokens never reach the browser (no XSS
 * exfiltration).
 *
 * <p>With {@code mindconnect.auth.enabled=true} the REST APIs take bearer tokens
 * only ({@link ApiAuthentication}), so they need no CSRF token; everything else
 * needs a session and a CSRF token. Without it every request runs as the dev user.
 */
@Configuration
@EnableWebSecurity
@ConditionalOnProperty(name = AdminUiConfig.FRAMED_BY_A_SHELL, havingValue = "false", matchIfMissing = true)
public class SecurityConfig {

    @Bean
    @Order(1)
    @ConditionalOnProperty(name = "mindconnect.auth.enabled", havingValue = "true")
    SecurityFilterChain apiFilterChain(HttpSecurity http, ApiAuthentication api) throws Exception {
        api.apply(http
            .securityMatcher("/api/**", "/v1/**")
            .cors(Customizer.withDefaults())
            .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
            .headers(headers -> headers.frameOptions(f -> f.sameOrigin())));
        return http.build();
    }

    @Bean
    @Order(2)
    @ConditionalOnProperty(name = "mindconnect.auth.enabled", havingValue = "true")
    SecurityFilterChain securedFilterChain(
            HttpSecurity http,
            ClientRegistrationRepository clientRegistrationRepository,
            UserRecorder userRecorder,
            AdminUi adminUi) throws Exception {

        // Only browser navigations are the post-login return target; a remembered
        // XHR call would show the user raw JSON after the OAuth round-trip.
        var htmlOnlyRequestCache = new HttpSessionRequestCache();
        htmlOnlyRequestCache.setRequestMatcher(htmlAcceptMatcher());

        http
            .cors(Customizer.withDefaults())
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/", "/favicon.ico",
                                 "/js/**", "/css/**",
                                 "/sui/**", "/sui-ext/**",
                                 // Where users start or restart the OAuth flow.
                                 "/login",
                                 // The login page wears the installation's logo and stylesheet.
                                 "/branding/**",
                                 // Public keys of the on-behalf tokens for the virtual environment server.
                                 "/.well-known/mc-virtual-env/jwks.json",
                                 "/error",
                                 NamespaceOnboardingFilter.NO_ACCESS).permitAll()
                .anyRequest().authenticated()
            )
            .requestCache(rc -> rc.requestCache(htmlOnlyRequestCache))
            .oauth2Login(oauth -> oauth
                .defaultSuccessUrl("/", false)
                // The user clicks to retry: no automatic redirect, no loops.
                .failureUrl("/login?error=oidc")
            )
            .logout(logout -> logout
                // GET, because the header renders logout as a plain link; logout
                // only ends the session and bounces to the IdP.
                .logoutRequestMatcher(new AntPathRequestMatcher("/admin/logout", "GET"))
                .logoutSuccessHandler(oidcLogoutSuccessHandler(clientRegistrationRepository))
            )
            .csrf(csrf -> csrf
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .csrfTokenRequestHandler(plainCsrfTokenHandler())
            )
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(htmlOrApiEntryPoint())
            )
            .addFilterBefore(new UserRecordingFilter(userRecorder), AuthorizationFilter.class)
            // Right after it, because it needs the user record.
            .addFilterAfter(new NamespaceOnboardingFilter(adminUi.namespaceOnboarding()), UserRecordingFilter.class);

        // Same-origin framing only: the admin shell embeds its own pages
        // (Swagger UI in the API section); foreign sites still can't frame us.
        http.headers(headers -> headers.frameOptions(f -> f.sameOrigin()));
        return http.build();
    }

    @Bean
    @ConditionalOnProperty(name = "mindconnect.auth.enabled", havingValue = "false", matchIfMissing = true)
    SecurityFilterChain openFilterChain(
            HttpSecurity http,
            @Value("${mindconnect.auth.dev-user:mc_user}") String devUser,
            UserRecorder userRecorder,
            AdminUi adminUi) throws Exception {
        http
            .cors(Customizer.withDefaults())
            .csrf(AbstractHttpConfigurer::disable)
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
            // Controllers read the user id from an OidcUser principal, so a fixed dev user stands in.
            .addFilterBefore(new DevUserFilter(devUser), AuthorizationFilter.class)
            .addFilterBefore(new UserRecordingFilter(userRecorder), AuthorizationFilter.class)
            .addFilterAfter(new NamespaceOnboardingFilter(adminUi.namespaceOnboarding()), UserRecordingFilter.class);
        // Same-origin framing only: the admin shell embeds its own pages
        // (Swagger UI in the API section); foreign sites still can't frame us.
        http.headers(headers -> headers.frameOptions(f -> f.sameOrigin()));
        return http.build();
    }

    /**
     * Spring's default CSRF handler hides the raw token behind a
     * BREACH-mitigation wrapper that JavaScript can't consume. The
     * attribute-handler restores the plain-token behaviour expected by SPAs
     * that read the cookie and echo it as a header.
     */
    private static CsrfTokenRequestAttributeHandler plainCsrfTokenHandler() {
        var csrfHandler = new CsrfTokenRequestAttributeHandler();
        csrfHandler.setCsrfRequestAttributeName(null);
        return csrfHandler;
    }

    /**
     * A 5-minute clock-skew tolerance for the ID token: a small drift between
     * this host and Keycloak (sleep/wake, a paused VM) would otherwise fail the
     * timestamp check and send the user into a login loop.
     */
    @Bean
    @ConditionalOnProperty(name = "mindconnect.auth.enabled", havingValue = "true")
    OidcIdTokenDecoderFactory idTokenDecoderFactory() {
        var factory = new OidcIdTokenDecoderFactory();
        factory.setJwtValidatorFactory((ClientRegistration registration) ->
                new JwtTimestampValidator(Duration.ofMinutes(5)));
        return factory;
    }

    /** An HTML request carrying the note that its user just signed out to come back as somebody else. */
    private RequestMatcher reloginMatcher() {
        RequestMatcher html = htmlAcceptMatcher();
        return request -> html.matches(request) && reloginCookie(request) != null;
    }

    /**
     * Straight to the provider, clearing the note first — the sign-out that
     * set it has ended the session there, so this is where the login form
     * actually appears.
     */
    private static org.springframework.security.web.AuthenticationEntryPoint reloginEntryPoint() {
        LoginUrlAuthenticationEntryPoint provider =
                new LoginUrlAuthenticationEntryPoint("/oauth2/authorization/keycloak");
        return (request, response, exception) -> {
            Cookie note = reloginCookie(request);
            if (note != null) {
                Cookie cleared = new Cookie(NamespaceOnboardingFilter.RELOGIN_COOKIE, "");
                cleared.setPath("/");
                cleared.setMaxAge(0);
                cleared.setHttpOnly(true);
                cleared.setSecure(request.isSecure());
                response.addCookie(cleared);
            }
            provider.commence(request, response, exception);
        };
    }

    private static Cookie reloginCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie cookie : cookies) {
            if (NamespaceOnboardingFilter.RELOGIN_COOKIE.equals(cookie.getName())) return cookie;
        }
        return null;
    }

    /**
     * HTML requests go to the {@code /login} landing page, everything else gets a
     * bare 401 so the SPA decides how to bounce the user. The landing page needs a
     * deliberate click, which ends any redirect loop after a failed OAuth callback.
     *
     * <p>A user who just signed out to come back as somebody else goes straight to
     * the provider; the cookie that says so is cleared as it is read, so this stays
     * a single hop.
     */
    private DelegatingAuthenticationEntryPoint htmlOrApiEntryPoint() {
        var entryPoints = new LinkedHashMap<RequestMatcher, org.springframework.security.web.AuthenticationEntryPoint>();
        entryPoints.put(reloginMatcher(), reloginEntryPoint());
        entryPoints.put(htmlAcceptMatcher(), new LoginUrlAuthenticationEntryPoint("/login"));

        var entryPoint = new DelegatingAuthenticationEntryPoint(entryPoints);
        entryPoint.setDefaultEntryPoint(new HttpStatusEntryPoint(org.springframework.http.HttpStatus.UNAUTHORIZED));
        return entryPoint;
    }

    /** Requests whose {@code Accept} header is exactly {@code text/html}. */
    private MediaTypeRequestMatcher htmlAcceptMatcher() {
        var m = new MediaTypeRequestMatcher(MediaType.TEXT_HTML);
        m.setUseEquals(true);
        return m;
    }

    /**
     * Calls Keycloak's end-session endpoint so the user is signed out at the
     * identity provider too, not just from the local session.
     */
    private OidcClientInitiatedLogoutSuccessHandler oidcLogoutSuccessHandler(
            ClientRegistrationRepository repo) {
        var handler = new OidcClientInitiatedLogoutSuccessHandler(repo);
        handler.setPostLogoutRedirectUri("{baseUrl}/");
        return handler;
    }
}
