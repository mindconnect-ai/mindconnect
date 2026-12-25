package ai.mindconnect.shell.starter;

import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.frame.Shell;
import ai.mindconnect.shell.frame.ShellBranding;
import ai.mindconnect.shell.frame.ShellHost;
import ai.mindconnect.shell.identity.InMemoryShellApiTokenService;
import ai.mindconnect.shell.identity.InMemoryShellUserService;
import ai.mindconnect.shell.identity.ShellApiTokenService;
import ai.mindconnect.shell.identity.ShellUserService;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.ui.endpoint.UiAppShell;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.util.stream.Stream;

/**
 * The shell of a Spring Boot host, from its configuration, its {@link ShellModule} beans and the modules on the
 * class path: mounted on the
 * router, seeded at start, told on every request who is looking, and with the users and API tokens of the
 * installation, in memory unless the host brings its own {@link ShellUserService} and {@link ShellApiTokenService}.
 *
 * <pre>
 * shell:
 *   enabled: true                # false: an application that can run without the shell keeps its own frame
 *   branding:
 *     title: Acme Workspace
 *     logo: /img/logo.svg        # optional
 *   auth:
 *     enabled: false             # true: sign in with the one OpenID Connect registration of the host
 *     dev-user: demo-user        # who everybody is while sign-in is off
 * </pre>
 */
@ConditionalOnProperty(name = "shell.enabled", havingValue = "true", matchIfMissing = true)
@AutoConfiguration
public class ShellAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    ShellUserService shellUserService() {
        return new InMemoryShellUserService(Clock.systemUTC());
    }

    @Bean
    @ConditionalOnMissingBean
    ShellApiTokenService shellApiTokenService() {
        return new InMemoryShellApiTokenService(Clock.systemUTC());
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    Shell shell(@Value("${shell.branding.title}") String title, @Value("${shell.branding.logo:#{null}}") String logo,
                @Value("${shell.auth.enabled:false}") boolean signIn,
                ShellUserService users, ShellApiTokenService tokens, ObjectProvider<ShellModule> modulesOfTheHost) {
        return new Shell(new ShellHost(new ShellBranding(title, logo),
                signIn ? ShellHost.SignIn.REQUIRED : ShellHost.SignIn.NONE),
                users, tokens,
                Stream.concat(modulesOfTheHost.orderedStream(), Shell.modulesOnClasspath().stream()).toList());
    }

    @Bean
    SignInRecorder shellSignInRecorder(ShellUserService users) {
        return new SignInRecorder(users);
    }

    @Bean
    ShellViewerController shellViewerController() {
        return new ShellViewerController();
    }

    /** The shell's document for the screens of the host's own controllers, which do not pass the router. */
    @Bean
    @ConditionalOnMissingBean
    UiAppShell shellDocument(Shell shell) {
        return shell.appShell();
    }

    @Bean
    UiRouterCustomizer shellScreens(Shell shell) {
        return shell::mountOn;
    }

    /** Whoever the security context says is calling; no viewer for a request of nobody. */
    @Bean
    UiRequestCustomizer shellViewer() {
        return (http, request) -> request.value(ShellViewer.class, () -> ShellViewerResolver
                .viewerOf(SecurityContextHolder.getContext().getAuthentication()).orElse(null));
    }

    /** Seeds what the modules bundle; while sign-in is off, the one user everybody is counts as signed in. */
    @Bean
    ApplicationRunner shellStart(Shell shell, ShellUserService users,
                                 @Value("${shell.auth.enabled:false}") boolean signIn,
                                 @Value("${shell.auth.dev-user:shell_user}") String devUser) {
        return arguments -> {
            shell.seed();
            if (!signIn) users.recordSignIn(new ShellViewer(devUser, devUser), null);
        };
    }
}
