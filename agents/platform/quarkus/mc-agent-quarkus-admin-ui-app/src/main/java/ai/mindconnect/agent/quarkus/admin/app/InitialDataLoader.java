package ai.mindconnect.agent.quarkus.admin.app;

import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SharedSetting;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

/**
 * Seeds the configured namespace with the bundled records when the application has started, so a
 * fresh installation opens with its default LLM configs and skills instead of empty lists.
 */
@Singleton
public class InitialDataLoader {

    void load(@Observes StartupEvent started, AdminUi adminUi, ThreadBoundScopeSupplier scope, PluginRegistry registry) {
        var startupNamespace = new Namespace(registry.getSetting(SharedSetting.NAMESPACE));
        StartupScope.run(scope, startupNamespace,
                () -> adminUi.installationAdminUi().namespaceSeeding().ensure(startupNamespace));
    }
}
