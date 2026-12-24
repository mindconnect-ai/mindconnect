package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeding;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SharedSetting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Seeds the start-up namespace ({@code mindconnect.namespace}) at start, so that
 * it has the content every jar ships under {@code initial-data/} before anybody
 * asks. It is the same seeding every other namespace gets on its first use
 * ({@link NamespaceSeeding}); what differs from the stored version is reviewed
 * on Install → Initial data updates, this only logs how many such records there are.
 */
@Component
public class InitialDataLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InitialDataLoader.class);

    private final NamespaceSeeding seeding;
    private final InitialDataUpdateService initialDataUpdateService;
    private final ThreadBoundScopeSupplier scope;
    private final Namespace startupNamespace;

    public InitialDataLoader(AdminUi adminUi, ThreadBoundScopeSupplier scope, PluginRegistry registry) {
        this.seeding = adminUi.installationAdminUi().namespaceSeeding();
        this.initialDataUpdateService = adminUi.installationAdminUi().initialDataUpdateService();
        this.scope = scope;
        this.startupNamespace = new Namespace(registry.getSetting(SharedSetting.NAMESPACE));
        // Whoever deletes a namespace, over the UI or the API: one created under its name later is seeded anew.
        registry.contribute(NamespacePurge.class, seeding::deleted);
        // The API reviews and applies the same updates the screen does.
        registry.provide(InitialDataUpdateService.class, () -> initialDataUpdateService);
    }

    /** Seeds run in the default namespace: the main thread binds no scope of its own. */
    @Override
    public void run(ApplicationArguments args) {
        StartupScope.run(scope, startupNamespace, this::load);
    }

    /** Seeds the bound namespace, then names the bundled records that differ from the stored ones. */
    public void load() {
        seeding.ensure(startupNamespace);
        try {
            List<String> changed = initialDataUpdateService.pending().stream()
                    .filter(pending -> pending.status() == InitialDataUpdateService.Status.CHANGED)
                    .map(InitialDataUpdateService.InitialDataUpdate::id)
                    .toList();
            if (!changed.isEmpty()) {
                log.info("{} bundled record(s) differ from the stored version in namespace '{}' — review them "
                        + "on Install → Initial data updates: {}", changed.size(), startupNamespace.value(), changed);
            }
        } catch (RuntimeException e) {
            log.warn("Could not compare the bundled records with the stored ones: {}", e.getMessage());
        }
    }
}
