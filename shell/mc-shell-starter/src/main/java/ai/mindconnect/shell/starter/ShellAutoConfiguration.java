package ai.mindconnect.shell.starter;

import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.frame.Shell;
import ai.mindconnect.shell.frame.ShellBranding;
import ai.mindconnect.shell.frame.ShellHost;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The shell of a Spring Boot host, from its configuration and the modules on the class path: mounted on the
 * router, seeded at start, and told on every request who is looking.
 *
 * <pre>
 * shell:
 *   branding:
 *     title: Acme Workspace
 *     logo: /img/logo.svg        # optional
 *   auth:
 *     enabled: false             # true: sign in with the one OpenID Connect registration of the host
 *     dev-user: demo-user        # who everybody is while sign-in is off
 * </pre>
 */
@AutoConfiguration
public class ShellAutoConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    Shell shell(@Value("${shell.branding.title}") String title, @Value("${shell.branding.logo:#{null}}") String logo,
                @Value("${shell.auth.enabled:false}") boolean signIn) {
        return new Shell(new ShellHost(new ShellBranding(title, logo),
                signIn ? ShellHost.SignIn.REQUIRED : ShellHost.SignIn.NONE), Shell.modulesOnClasspath());
    }

    @Bean
    UiRouterCustomizer shellScreens(Shell shell) {
        return shell::mountOn;
    }

    /** The signed-in user where people sign in, the configured one otherwise; no viewer for a request of nobody. */
    @Bean
    UiRequestCustomizer shellViewer(@Value("${shell.auth.enabled:false}") boolean signIn,
                                    @Value("${shell.auth.dev-user:shell_user}") String devUser) {
        ShellViewer everybody = new ShellViewer(devUser, devUser);
        return (http, request) -> request.value(ShellViewer.class, () -> signIn
                ? ShellViewerResolver.viewerOf(SecurityContextHolder.getContext().getAuthentication()).orElse(null)
                : everybody);
    }

    @Bean
    ApplicationRunner shellSeeding(Shell shell) {
        return arguments -> shell.seed();
    }
}
