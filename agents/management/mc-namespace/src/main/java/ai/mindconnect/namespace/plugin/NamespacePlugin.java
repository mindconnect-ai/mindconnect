package ai.mindconnect.namespace.plugin;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.env.EnvVarSource;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.namespace.adapter.env.EncryptingNamespaceRepository;
import ai.mindconnect.namespace.adapter.env.NamespaceEnvVarResolver;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.namespace.port.out.NamespaceRepository;
import ai.mindconnect.namespace.port.out.UserEmails;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * The namespaces of an installation, in the runtime they feed: the runtime
 * asks a namespace's variables for a configuration's {@code ${VAR}}, so the
 * store lives where the runtime is built, not in the host around it — a host
 * bean would need the runtime's mapper before the runtime exists. The store is
 * the {@link NamespaceRepositoryFactory} a store plugin provides, in memory
 * where none does.
 *
 * <p>Installation-wide: it is the store that says which namespaces exist. A
 * namespace's variables are secrets, kept encrypted when the registry has an
 * {@link EncryptionHelper}. A deleted namespace's data goes with every
 * {@link NamespacePurge} contributed; the address behind a user id is the
 * registry's {@link UserEmails}, nobody's where none is provided.
 */
public final class NamespacePlugin implements Plugin {

    private static final Logger log = LoggerFactory.getLogger(NamespacePlugin.class);

    /** The installation's own namespace, which nobody deletes. */
    public static final Setting<String> DEFAULT_NAMESPACE = Setting.text("namespace",
            "the installation's own namespace, which nobody deletes").defaultsTo("local");

    /** What a bare name becomes an address with. */
    public static final Setting<String> EMAIL_DOMAIN = Setting.text("email-domain",
            "what a bare name becomes an address with").defaultsTo("");

    /**
     * Who shapes the default namespace, comma-separated — and naming anybody closes it: an
     * installation that lists its people has said that being signed in is not the same as being let
     * in. Blank leaves it open to every signed-in user.
     */
    public static final Setting<String> DEFAULT_ADMINS = Setting.text("namespace-admins",
            "who shapes the default namespace, comma-separated; blank leaves it open to everybody signed in")
            .defaultsTo("");

    /** The installation's data directory: the key every store on files of an installation reads. */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    @Override
    public String name() {
        return "namespaces";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(DEFAULT_NAMESPACE, EMAIL_DOMAIN, DEFAULT_ADMINS);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(NamespaceRepositoryFactory.class, () -> InMemoryNamespaceRepository::new);
        registry.provideDefault(UserEmails.class, UserEmails::none);
        registry.provide(NamespaceRepository.class,
                () -> encrypting(registry.get(NamespaceRepositoryFactory.class).namespaces(), registry));
        // One purge that asks for the others when a namespace is deleted: by then the host has contributed them.
        NamespacePurge every = namespace -> registry.all(NamespacePurge.class).forEach(purge -> purge.purge(namespace));
        registry.provide(NamespaceService.class, () -> {
            String emailDomain = registry.setting(EMAIL_DOMAIN);
            return new DefaultNamespaceService(registry.get(NamespaceRepository.class),
                    new Namespace(registry.setting(DEFAULT_NAMESPACE)), Clock.systemUTC(), List.of(every),
                    registry.get(UserEmails.class), emailDomain, admins(registry.setting(DEFAULT_ADMINS), emailDomain));
        });
        registry.contribute(EnvVarSource.class, new EnvVarSource(() -> new NamespaceEnvVarResolver(
                registry.get(NamespaceRepository.class), registry.get(ScopeSupplier.class))));
    }

    /** The listed people as addresses, a bare name at the installation's domain. */
    static List<Email> admins(String listed, String emailDomain) {
        return Arrays.stream(listed.split(",")).map(String::strip).filter(entry -> !entry.isEmpty())
                .map(entry -> Email.qualified(entry, emailDomain)).toList();
    }

    private static NamespaceRepository encrypting(NamespaceRepository repository, PluginRegistry registry) {
        EncryptionHelper encryption = registry.find(EncryptionHelper.class).orElse(null);
        if (encryption == null) {
            log.warn("No EncryptionHelper — a namespace's variables are stored unencrypted");
            return repository;
        }
        EncryptingNamespaceRepository encrypting = new EncryptingNamespaceRepository(repository, encryption);
        int rewritten = encrypting.rewriteEarlierScheme();
        if (rewritten > 0) {
            log.info("{} namespace record(s) rewritten from the earlier encryption scheme to AES-GCM", rewritten);
        }
        return encrypting;
    }
}
