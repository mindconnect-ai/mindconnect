package ai.mindconnect.shell.demo.app;

import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.frame.Shell;
import ai.mindconnect.shell.frame.ShellBranding;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * What this host supplies to the shell: the branding, the modules found on the class path, the router to mount
 * them on and who is looking; and it seeds what the modules bundle at start.
 */
@Configuration(proxyBeanMethods = false)
public class ShellDemoConfig {

    @Bean(destroyMethod = "close")
    Shell shell(@Value("${shell.branding.title}") String title) {
        return new Shell(new ShellBranding(title, null), Shell.modulesOnClasspath());
    }

    @Bean
    UiRouterCustomizer shellScreens(Shell shell) {
        return shell::mountOn;
    }

    @Bean
    UiRequestCustomizer shellViewer(@Value("${shell.demo.user}") String user) {
        ShellViewer viewer = new ShellViewer(user, user);
        return (http, request) -> request.value(ShellViewer.class, () -> viewer);
    }

    @Bean
    ApplicationRunner shellSeeding(Shell shell) {
        return arguments -> shell.seed();
    }
}
