package ai.mindconnect.namespace.plugin;

import ai.mindconnect.plugin.SharedSetting;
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
import ai.mindconnect.namespace.service.NamespaceGrants;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * The namespaces of an installation, in the runtime they feed: the runtime
 * asks a namespace's variables for a configuration's {@code ${VAR}}, so the
 * store lives where the runtime is built, not in the host around it — a host
 * bean would need the runtime's mapper before the runtime exists. In memory
 * where no store plugin says otherwise.
 *
 * <p>Installation-wide: it is the store that says which namespaces exist. A
 * namespace's variables are secrets, kept encrypted when the registry has an
 * {@link EncryptionHelper}.
 */
public final class NamespacePlugin implements Plugin {

    private static final Logger log = LoggerFactory.getLogger(NamespacePlugin.class);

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

    /** In {@link #CREATORS}: every signed-in user. */
    public static final String EVERYBODY = "*";

    /**
     * Who may create namespaces of their own, comma-separated e-mail addresses; {@code *} lets every
     * signed-in user. Blank lets nobody: the installation's namespaces come from its configuration.
     */
    public static final Setting<String> CREATORS = Setting.text("namespace-creators",
            "who may create namespaces, comma-separated addresses, * for everybody signed in; blank for nobody")
            .defaultsTo("");

    @Override
    public String name() {
        return "namespaces";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SharedSetting.NAMESPACE, EMAIL_DOMAIN, DEFAULT_ADMINS, CREATORS);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(NamespaceRepositoryFactory.class, () -> InMemoryNamespaceRepository::new);
        registry.provideDefault(UserEmails.class, UserEmails::none);
        registry.provide(NamespaceRepository.class,
                () -> encrypting(registry.get(NamespaceRepositoryFactory.class).namespaces(), registry));
        // One purge that asks for the others when a namespace is deleted: by then the host has contributed them.
        // The store's own comes last, as the others may read the namespace's data to find what to remove.
        NamespacePurge every = namespace -> {
            registry.all(NamespacePurge.class).forEach(purge -> purge.purge(namespace));
            registry.get(NamespaceRepositoryFactory.class).purge(namespace);
        };
        registry.provide(NamespaceService.class, () -> {
            String emailDomain = registry.setting(EMAIL_DOMAIN);
            return new DefaultNamespaceService(registry.get(NamespaceRepository.class),
                    new Namespace(registry.setting(SharedSetting.NAMESPACE)), Clock.systemUTC(), List.of(every),
                    registry.get(UserEmails.class), emailDomain, grants(registry.setting(DEFAULT_ADMINS),
                            registry.setting(CREATORS), emailDomain));
        });
        registry.contribute(EnvVarSource.class, new EnvVarSource(() -> new NamespaceEnvVarResolver(
                registry.get(NamespaceRepository.class), registry.get(ScopeSupplier.class))));
    }

    /** The default namespace's admins and the creators of namespaces as the settings list them. */
    static NamespaceGrants grants(String defaultAdmins, String creators, String emailDomain) {
        List<String> listed = Arrays.stream(creators.split(",")).map(String::strip).toList();
        return NamespaceGrants.of().withDefaultAdmins(admins(defaultAdmins, emailDomain))
                .withCreators(admins(creators.replace(EVERYBODY, ""), emailDomain))
                .withEveryoneCreating(listed.contains(EVERYBODY));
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
