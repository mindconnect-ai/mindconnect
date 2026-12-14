package ai.mindconnect.extension.demo;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;

/**
 * Joins the host through an auto-configuration, not component scanning —
 * the host scans its own packages only. Two beans: the plugin, which the
 * runtime starter installs while it builds the runtime (a Spring host
 * installs the plugins it finds as beans; a library host finds the same
 * class through {@code ServiceLoader}), and the controller, which needs the
 * built runtime and a web layer to answer on.
 */
@AutoConfiguration(beforeName = "ai.mindconnect.agent.starter.session.SessionAutoConfiguration")
public class DemoDungeonAutoConfiguration {

    @Bean
    DemoPlugin demoPlugin() {
        return new DemoPlugin();
    }

    @Bean
    @ConditionalOnWebApplication
    DungeonController dungeonController(LocalManagementRuntime runtime) {
        return new DungeonController(runtime);
    }
}
