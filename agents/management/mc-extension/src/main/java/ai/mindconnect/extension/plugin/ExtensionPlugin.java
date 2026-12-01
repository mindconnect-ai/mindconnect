package ai.mindconnect.extension.plugin;

import ai.mindconnect.extension.service.DefaultExtensionService;
import ai.mindconnect.extension.service.ExtensionToolRegistry;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.extension.adapter.classpath.ClasspathManifests;
import ai.mindconnect.extension.domain.ExtensionRegistry;
import ai.mindconnect.extension.port.out.BrandActivationRepository;
import ai.mindconnect.extension.port.out.ExtensionActivationRepository;
import ai.mindconnect.extension.port.out.InstalledSeedRepository;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.extension.adapter.memory.InMemoryBrandActivationRepository;
import ai.mindconnect.extension.adapter.memory.InMemoryExtensionActivationRepository;
import ai.mindconnect.extension.adapter.memory.InMemoryInstalledSeedRepository;

import ai.mindconnect.extension.port.in.ExtensionService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The extensions of an installation, in the runtime they feed: the manifests
 * on the classpath, a namespace's decisions and the {@link ExtensionService}
 * over both, and the layer that lets those decisions reach the tool registry,
 * so a switched-off extension's tools are gone for that namespace. The stores
 * live where the runtime is built, because the runtime asks the service while
 * it resolves tools: the {@link ExtensionRepositoryFactory} a store plugin
 * provides, in memory where none does.
 *
 * <p>{@code strict} decides what a problem with a manifest means: {@code false}
 * logs it, {@code true} refuses to start — for an installation that wants
 * nothing on its classpath it has not been told about.
 */
public final class ExtensionPlugin implements Plugin {

    private static final Logger log = LoggerFactory.getLogger(ExtensionPlugin.class);

    /** Whether a problem with a manifest refuses the start. */
    public static final Setting<Boolean> STRICT = Setting.flag("extensions.strict",
            "whether a problem with a manifest refuses the start").defaultsTo(false);

    /** The extensions the operator switched off everywhere, by id, comma-separated; blank for none. */
    public static final Setting<String> DISABLED = Setting.text("extensions.disabled",
            "the extensions the operator switched off everywhere, by id, comma-separated").defaultsTo("");

    /** The installation's data directory: the key every store on files of an installation reads. */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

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
        // The loader of the host that installs this, not of the thread that first asks.
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        registry.provideDefault(ExtensionRepositoryFactory.class, () -> new ExtensionRepositoryFactory() {
            @Override public ExtensionActivationRepository activations() { return new InMemoryExtensionActivationRepository(); }
            @Override public InstalledSeedRepository installedSeeds() { return new InMemoryInstalledSeedRepository(); }
            @Override public BrandActivationRepository brands() { return new InMemoryBrandActivationRepository(); }
        });
        Supplier<ExtensionRepositoryFactory> stores = registry.supplier(ExtensionRepositoryFactory.class);
        registry.provide(ExtensionRegistry.class,
                () -> checked(registry.setting(STRICT), ClasspathManifests.load(classLoader, registry.get(JsonMapperFactory.class))));
        registry.provide(ExtensionActivationRepository.class, () -> stores.get().activations());
        registry.provide(InstalledSeedRepository.class, () -> stores.get().installedSeeds());
        registry.provide(BrandActivationRepository.class, () -> stores.get().brands());
        // Told the brand of the namespace at hand per call; without a namespace service there are no brands.
        registry.provide(ExtensionService.class, () -> new DefaultExtensionService(registry.get(ExtensionRegistry.class),
                registry.get(ExtensionActivationRepository.class), registry.get(BrandActivationRepository.class),
                () -> currentBrand(registry), disabledByOperator(registry.setting(DISABLED))));
        // Over the operator's settings and the classpath's offer, so this is the outermost
        // layer: a namespace's decision is the last word on a tool.
        registry.contribute(ToolRegistryPlugin.Layer.class,
                toolRegistry -> new ExtensionToolRegistry(toolRegistry, registry.get(ExtensionService.class)));
    }

    private static Optional<String> currentBrand(PluginRegistry registry) {
        Optional<NamespaceService> namespaces = registry.find(NamespaceService.class);
        if (namespaces.isEmpty()) return Optional.empty();
        return namespaces.get().find(registry.get(ScopeSupplier.class).namespace())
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
