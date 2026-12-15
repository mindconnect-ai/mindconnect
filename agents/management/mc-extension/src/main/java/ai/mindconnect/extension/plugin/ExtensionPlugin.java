package ai.mindconnect.extension.plugin;

import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.MultiToolProvider;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.extension.adapter.classpath.ClasspathAudit;
import ai.mindconnect.extension.adapter.classpath.ClasspathManifests;
import ai.mindconnect.extension.adapter.classpath.ContributionChecker;
import ai.mindconnect.extension.adapter.classpath.ExtensionAudit;
import ai.mindconnect.extension.adapter.memory.InMemoryBrandActivationRepository;
import ai.mindconnect.extension.adapter.memory.InMemoryExtensionActivationRepository;
import ai.mindconnect.extension.adapter.memory.InMemoryInstalledSeedRepository;
import ai.mindconnect.extension.domain.ExtensionRegistry;
import ai.mindconnect.extension.port.out.BrandActivationRepository;
import ai.mindconnect.extension.port.out.ExtensionActivationRepository;
import ai.mindconnect.extension.port.out.InstalledSeedRepository;
import ai.mindconnect.extension.service.DefaultExtensionService;
import ai.mindconnect.extension.service.ExtensionToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SharedSetting;

import ai.mindconnect.extension.port.in.ExtensionService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The extensions of an installation: the manifests on the classpath, a
 * namespace's decisions and the {@link ExtensionService} over both, so a
 * switched-off extension's tools are gone for that namespace. The stores live
 * where the runtime is built, because the runtime asks the service while it
 * resolves tools.
 *
 * <p>{@code strict} decides what a problem with a manifest means, and what a jar that brings providers
 * without a manifest means: {@code false} logs it, {@code true} refuses to start — for an installation
 * that wants nothing on its classpath it has not been told about.
 */
public final class ExtensionPlugin implements Plugin {

    private static final Logger log = LoggerFactory.getLogger(ExtensionPlugin.class);

    /** The service interfaces the host loads from the classpath — what the audit looks at. */
    static final List<Class<?>> CLASSPATH_SPIS = List.of(ToolFactory.class, MultiToolProvider.class, Plugin.class);

    /** Whether a problem with a manifest refuses the start. */
    public static final Setting<Boolean> STRICT = Setting.flag("extensions.strict",
            "whether a problem with a manifest refuses the start").defaultsTo(false);

    /** The extensions the operator switched off everywhere, by id, comma-separated; blank for none. */
    public static final Setting<String> DISABLED = Setting.text("extensions.disabled",
            "the extensions the operator switched off everywhere, by id, comma-separated").defaultsTo("");

    private PluginRegistry installedIn;

    @Override
    public String name() {
        return "extensions";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(STRICT, DISABLED);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.before(RegistryHook.START, RegistryHook.preparing(this::prepare));
        // The loader of the host that installs this, not of the thread that first asks.
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        registry.provideDefault(ExtensionRepositoryFactory.class, () -> new ExtensionRepositoryFactory() {
            @Override public ExtensionActivationRepository activations() { return new InMemoryExtensionActivationRepository(); }
            @Override public InstalledSeedRepository installedSeeds() { return new InMemoryInstalledSeedRepository(); }
            @Override public BrandActivationRepository brands() { return new InMemoryBrandActivationRepository(); }
        });
        Supplier<ExtensionRepositoryFactory> stores = registry.supplier(ExtensionRepositoryFactory.class);
        registry.provide(ExtensionRegistry.class,
                () -> checked(registry.getSetting(STRICT), ClasspathManifests.load(classLoader, registry.get(JsonMapperFactory.class))));
        registry.provide(ExtensionActivationRepository.class, () -> stores.get().activations());
        registry.provide(InstalledSeedRepository.class, () -> stores.get().installedSeeds());
        registry.provide(BrandActivationRepository.class, () -> stores.get().brands());
        // Told the namespace at hand and its brand per call; without a namespace service there are no brands.
        registry.provide(ExtensionService.class, () -> new DefaultExtensionService(registry.get(ExtensionRegistry.class),
                registry.get(ExtensionActivationRepository.class), registry.get(BrandActivationRepository.class),
                () -> currentBrand(registry), () -> registry.get(ScopeSupplier.class).namespace(),
                disabledByOperator(registry.getSetting(DISABLED))));
        // Over the operator's settings and the classpath's offer, so this is the outermost
        // layer: a namespace's decision is the last word on a tool.
        registry.contribute(ToolRegistryPlugin.Layer.class,
                toolRegistry -> new ExtensionToolRegistry(toolRegistry, registry.get(ExtensionService.class)), Ordered.LAST);
        registry.provide(ExtensionAudit.class, () -> audit(classLoader, registry));
        // The tool names from the bottom registry, before any namespace's decision or operator's setting took
        // something away; none where the runtime has no tools.
        registry.provide(ContributionChecker.class, () -> new ContributionChecker(classLoader,
                () -> registry.find(ToolRegistry.class).map(tools -> tools.root().knownToolNames()).orElse(Set.of())));
        installedIn = registry;
    }

    /** Audits the classpath at start, so a strict installation refuses to start on a jar without a manifest. */
    private void prepare() {
        installedIn.get(ExtensionAudit.class);
    }

    private static ExtensionAudit audit(ClassLoader classLoader, PluginRegistry registry) {
        var unmanaged = ClasspathAudit.unmanaged(classLoader, CLASSPATH_SPIS, registry.get(ExtensionRegistry.class));
        for (ClasspathAudit.UnmanagedJar jar : unmanaged) {
            log.warn("Extension audit: {} brings {} without a {} — declare it, or it stays unmanaged",
                    jar.jar(), jar.providers(), ClasspathManifests.RESOURCE);
        }
        if (registry.getSetting(STRICT) && !unmanaged.isEmpty()) {
            throw new IllegalStateException("Refusing to start with " + unmanaged.size()
                    + " jar(s) that bring providers without a manifest (mindconnect.extensions.strict=true): "
                    + unmanaged.stream().map(ClasspathAudit.UnmanagedJar::jar).toList());
        }
        return new ExtensionAudit(unmanaged);
    }

    private static Optional<String> currentBrand(PluginRegistry registry) {
        Optional<NamespaceService> namespaces = registry.find(NamespaceService.class);
        if (namespaces.isEmpty()) return Optional.empty();
        return namespaces.get().findNamespace(registry.get(ScopeSupplier.class).namespace())
                .map(NamespaceDefinition::brand).map(Namespace::value);
    }

    /** The ids in the setting; said once, so the operator sees what they switched off. */
    private static Set<String> disabledByOperator(String disabled) {
        Set<String> ids = Arrays.stream(disabled.split(",")).map(String::strip).filter(id -> !id.isEmpty())
                .collect(Collectors.toSet());
        if (!ids.isEmpty()) {
            log.info("Extensions switched off by the operator: {}", ids);
        }
        return ids;
    }

    private static ExtensionRegistry checked(boolean strict, ExtensionRegistry extensionRegistry) {
        if (extensionRegistry.hasProblems()) {
            for (ExtensionRegistry.Problem problem : extensionRegistry.problems()) {
                log.warn("Extension problem: {}", problem);
            }
            if (strict) {
                throw new IllegalStateException("Refusing to start with " + extensionRegistry.problems().size()
                        + " extension problem(s) (mindconnect.extensions.strict=true): " + extensionRegistry.problems());
            }
        }
        log.info("Extensions: {} found on the classpath", extensionRegistry.size());
        return extensionRegistry;
    }
}
