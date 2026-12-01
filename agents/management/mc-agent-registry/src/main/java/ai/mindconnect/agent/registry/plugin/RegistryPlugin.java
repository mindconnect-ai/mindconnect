package ai.mindconnect.agent.registry.plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.registry.adapter.installer.AgentDefinitionInstaller;
import ai.mindconnect.agent.registry.adapter.installer.LlmConfigInstaller;
import ai.mindconnect.agent.registry.adapter.installer.SkillInstaller;
import ai.mindconnect.agent.registry.adapter.memory.InMemoryRegistrySourceRepository;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.agent.registry.port.out.RegistryClient;
import ai.mindconnect.agent.registry.port.out.RegistryInstaller;
import ai.mindconnect.agent.registry.port.out.RegistrySourceRepository;
import ai.mindconnect.agent.registry.port.out.RegistrySourceSeed;
import ai.mindconnect.agent.registry.service.DefaultRegistryService;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.NamespaceFirstUse;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * The agent registries of an installation: where their sources are kept — the
 * {@link RegistrySourceRepository} a store plugin provides, in memory where none
 * does — and the {@link RegistryService} that browses them through the
 * registry's {@link RegistryClient} and installs what they offer. It installs
 * skills, LLM configurations and agents where the runtime keeps them, and with
 * every {@link RegistryInstaller} contributed or a {@link RegistryInstallerSource}
 * names.
 *
 * <p>Each namespace's sources are seeded the first time the namespace is used,
 * by every {@link RegistrySourceSeed} contributed, in order, and then with the
 * configured default source where it has none.
 */
public final class RegistryPlugin implements Plugin {

    private static final Logger log = LoggerFactory.getLogger(RegistryPlugin.class);

    /** A registry added to a namespace without any, such as {@code owner/repo}; blank for none. */
    public static final Setting<String> DEFAULT_SOURCE = Setting.text("registry.default-source",
            "a registry added to a namespace without any, such as owner/repo; blank for none").defaultsTo("");

    /** The namespace start-up works in. */
    public static final Setting<String> STARTUP_NAMESPACE = Setting.text("namespace",
            "the installation's own namespace, which start-up works in").defaultsTo("local");

    private PluginRegistry installedIn;

    @Override
    public String name() {
        return "agent-registry";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(DEFAULT_SOURCE);
    }

    @Override
    public void install(PluginRegistry registry) {
        installedIn = registry;
        registry.provideDefault(RegistrySourceRepository.class, InMemoryRegistrySourceRepository::new);
        registry.provideDefault(RegistryInstallerSource.class, () -> List::of);
        // Built in the start-up scope: the service counts the sources as it starts, in a namespace.
        registry.provide(RegistryService.class, () -> StartupScope.call(registry.get(ScopeSupplier.class),
                new Namespace(registry.setting(STARTUP_NAMESPACE)),
                () -> new DefaultRegistryService(registry.get(RegistrySourceRepository.class),
                        registry.get(RegistryClient.class), installers(registry))));
    }

    /** Seeds the start-up namespace now, every other one the first time it is used. */
    @Override
    public void start() {
        ScopeSupplier scope = installedIn.get(ScopeSupplier.class);
        Consumer<Namespace> prepare = namespace -> {
            RegistrySourceRepository registrySourceRepository = installedIn.get(RegistrySourceRepository.class);
            installedIn.all(RegistrySourceSeed.class).forEach(seed -> seed.seed(registrySourceRepository));
            // Last: the default only where nothing else came in.
            seedDefault(registrySourceRepository, installedIn.setting(DEFAULT_SOURCE));
        };
        if (scope instanceof ThreadBoundScopeSupplier bound) {
            bound.onBind(new NamespaceFirstUse("Registry sources", prepare));
        } else {
            Namespace startup = new Namespace(installedIn.setting(STARTUP_NAMESPACE));
            StartupScope.run(scope, startup, () -> prepare.accept(startup));
        }
    }

    /** The runtime's own installers where it keeps such things, then those contributed, then the host's. */
    private static List<RegistryInstaller> installers(PluginRegistry registry) {
        List<RegistryInstaller> installers = new ArrayList<>();
        registry.find(SkillRepository.class).ifPresent(skillRepository -> installers.add(new SkillInstaller(skillRepository)));
        registry.find(LlmConfigRepository.class).ifPresent(llmConfigRepository ->
                installers.add(new LlmConfigInstaller(llmConfigRepository, registry.get(JsonMapperFactory.class))));
        registry.find(AgentManagement.class).ifPresent(agentManagement ->
                installers.add(new AgentDefinitionInstaller(agentManagement, registry.get(JsonMapperFactory.class))));
        installers.addAll(registry.all(RegistryInstaller.class));
        installers.addAll(registry.get(RegistryInstallerSource.class).installers());
        return installers;
    }

    /**
     * Adds the configured default registry unless there are sources already. Only ever adds: an
     * operator who deleted it meant to, and a start that puts it back would be a bug report.
     */
    private static void seedDefault(RegistrySourceRepository registrySourceRepository, String defaultSource) {
        if (defaultSource.isBlank()) {
            return;
        }
        try {
            RegistrySource source = RegistrySource.of(defaultSource);
            if (registrySourceRepository.findById(source.id()).isEmpty() && registrySourceRepository.findAll().isEmpty()) {
                registrySourceRepository.save(source);
                log.info("Seeded the default registry {}", source.coordinates());
            }
        } catch (RuntimeException e) {
            log.warn("mindconnect.registry.default-source '{}' is not a registry: {}", defaultSource, e.getMessage());
        }
    }
}
