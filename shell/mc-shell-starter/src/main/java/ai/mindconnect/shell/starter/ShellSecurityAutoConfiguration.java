package ai.mindconnect.shell.starter;

import ai.mindconnect.shell.frame.Shell;
import ai.mindconnect.shell.identity.ShellApiTokenService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Sign-in for every host of the shell, so no application brings its own. With {@code shell.auth.enabled} the
 * OpenID Connect flow runs here and the browser rides a server-side session, so tokens never reach it; without
 * it nothing is asked for and everybody is the configured user. A script calls {@code /api/**} with a personal API token. An application that wants other chains declares them ahead of these.
 */
@AutoConfiguration(beforeName = {
        "org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration",
        "org.springframework.boot.autoconfigure.security.oauth2.client.servlet.OAuth2ClientWebSecurityAutoConfiguration"})
public class ShellSecurityAutoConfiguration {

    /** The REST APIs of the applications take a personal API token and nothing else, so they need no CSRF token. */
    @Bean
    @Order(1)
    @ConditionalOnProperty(name = "shell.auth.enabled", havingValue = "true")
    SecurityFilterChain shellApiFilterChain(HttpSecurity http, ShellApiTokenService tokens) throws Exception {
        return http
                .securityMatcher("/api/**")
                .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                .addFilterBefore(new ApiTokenFilter(tokens), AuthorizationFilter.class)
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .build();
    }

    @Bean
    @Order(2)
    @ConditionalOnProperty(name = "shell.auth.enabled", havingValue = "true")
    SecurityFilterChain shellSignInFilterChain(HttpSecurity http, ClientRegistrationRepository registrations)
            throws Exception {
        RequestMatcher browserNavigation = browserNavigation();
        // Only a navigation is where the browser returns to after signing in; a remembered fetch would show raw JSON.
        var navigationsOnly = new HttpSessionRequestCache();
        navigationsOnly.setRequestMatcher(browserNavigation);
        var signedOutAtTheProvider = new OidcClientInitiatedLogoutSuccessHandler(registrations);
        signedOutAtTheProvider.setPostLogoutRedirectUri("{baseUrl}/");
        // The renderer reads the token from the cookie and sends it back as a header, which needs it plain.
        var plainToken = new CsrfTokenRequestAttributeHandler();
        plainToken.setCsrfRequestAttributeName(null);
        return http
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/sui/**", "/sui-ext/**", "/shell/*.css", "/favicon.ico", "/error").permitAll()
                        .anyRequest().authenticated())
                .requestCache(cache -> cache.requestCache(navigationsOnly))
                .oauth2Login(Customizer.withDefaults())
                // A fetch of the renderer is told that nobody is signed in; only a navigation is sent to the provider.
                .exceptionHandling(handling -> handling.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), new NegatedRequestMatcher(browserNavigation)))
                .logout(logout -> logout
                        .logoutRequestMatcher(PathPatternRequestMatcher.withDefaults().matcher(Shell.SIGN_OUT))
                        .logoutSuccessHandler(signedOutAtTheProvider))
                .csrf(csrf -> csrf.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(plainToken))
                .build();
    }

    @Bean
    @ConditionalOnProperty(name = "shell.auth.enabled", havingValue = "false", matchIfMissing = true)
    SecurityFilterChain shellOpenFilterChain(HttpSecurity http,
                                             @Value("${shell.auth.dev-user:shell_user}") String devUser)
            throws Exception {
        return http
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .addFilterBefore(new ConfiguredUserFilter(devUser), AuthorizationFilter.class)
                .csrf(AbstractHttpConfigurer::disable)
                .build();
    }

    private static RequestMatcher browserNavigation() {
        var html = new MediaTypeRequestMatcher(MediaType.TEXT_HTML);
        html.setUseEquals(true);
        return html;
    }
}
