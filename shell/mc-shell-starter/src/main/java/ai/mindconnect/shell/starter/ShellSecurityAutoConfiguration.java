package ai.mindconnect.shell.starter;

import ai.mindconnect.shell.frame.Shell;
import ai.mindconnect.shell.identity.ShellApiTokenService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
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

import java.time.Duration;

/**
 * The one security configuration of a host of the shell, so no application brings a filter chain. With
 * {@code shell.auth.enabled} the OpenID Connect flow runs here and the browser rides a server-side session, so
 * tokens never reach it, and the REST APIs ({@code shell.api.paths}) take what {@link ShellApiAuthentication}
 * accepts; without it nothing is asked for and everybody is the configured user. What an application needs on
 * top it adds as a {@link ShellSecurityCustomizer}.
 */
@ConditionalOnProperty(name = "shell.enabled", havingValue = "true", matchIfMissing = true)
@AutoConfiguration(beforeName = {
        "org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration",
        "org.springframework.boot.autoconfigure.security.oauth2.client.servlet.OAuth2ClientWebSecurityAutoConfiguration"})
public class ShellSecurityAutoConfiguration {

    /** A personal API token and nothing else, so the REST APIs need neither a session nor a CSRF token. */
    @Bean
    @ConditionalOnMissingBean
    ShellApiAuthentication shellApiAuthentication(ShellApiTokenService tokens) {
        return http -> http
                .addFilterBefore(new ApiTokenFilter(tokens), AuthorizationFilter.class)
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable);
    }

    @Bean
    @Order(1)
    @ConditionalOnProperty(name = "shell.auth.enabled", havingValue = "true")
    SecurityFilterChain shellApiFilterChain(HttpSecurity http, ShellApiAuthentication authentication,
                                            @Value("${shell.api.paths:/api/**}") String[] apiPaths,
                                            ObjectProvider<ShellSecurityCustomizer> applications) throws Exception {
        http.securityMatcher(apiPaths);
        for (ShellSecurityCustomizer application : applications.orderedStream().toList()) {
            application.api(http);
        }
        authentication.apply(http.authorizeHttpRequests(requests -> requests.anyRequest().authenticated()));
        return http.build();
    }

    @Bean
    @Order(2)
    @ConditionalOnProperty(name = "shell.auth.enabled", havingValue = "true")
    SecurityFilterChain shellSignInFilterChain(HttpSecurity http, ClientRegistrationRepository registrations,
                                               ObjectProvider<ShellSecurityCustomizer> applications)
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
        for (ShellSecurityCustomizer application : applications.orderedStream().toList()) {
            application.browser(http);
        }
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

    /** A provider's clock and this one's differ; an ID token issued "in the future" by seconds is still good. */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "shell.auth.enabled", havingValue = "true")
    OidcIdTokenDecoderFactory shellIdTokenDecoderFactory() {
        var factory = new OidcIdTokenDecoderFactory();
        factory.setJwtValidatorFactory(registration -> new JwtTimestampValidator(Duration.ofMinutes(5)));
        return factory;
    }

    @Bean
    @ConditionalOnProperty(name = "shell.auth.enabled", havingValue = "false", matchIfMissing = true)
    SecurityFilterChain shellOpenFilterChain(HttpSecurity http,
                                             @Value("${shell.auth.dev-user:shell_user}") String devUser,
                                             ObjectProvider<ShellSecurityCustomizer> applications)
            throws Exception {
        http.addFilterBefore(new ConfiguredUserFilter(devUser), AuthorizationFilter.class);
        for (ShellSecurityCustomizer application : applications.orderedStream().toList()) {
            application.browser(http);
        }
        return http
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .csrf(AbstractHttpConfigurer::disable)
                .build();
    }

    private static RequestMatcher browserNavigation() {
        var html = new MediaTypeRequestMatcher(MediaType.TEXT_HTML);
        html.setUseEquals(true);
        return html;
    }
}
