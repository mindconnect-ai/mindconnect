package ai.mindconnect.agent.quarkus.namespace;

import ai.mindconnect.agent.host.namespace.NamespaceHostPlugin;
import ai.mindconnect.agent.host.namespace.StoredUserEmailResolver;
import ai.mindconnect.agent.host.runtime.HostSetting;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.SettingSource;
import io.quarkus.arc.All;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import java.util.List;

/** What a server with namespaces adds to the application: a strict scope and the host's part of the namespaces. */
@Singleton
public class NamespaceProducer {

    /**
     * Where this server works: a scope bound per call and per queued task. It is strict: a thread
     * that touches a store without a bound scope fails instead of quietly working in the default
     * namespace, because on a server that silence is a leak between namespaces.
     */
    @Produces
    @Singleton
    ThreadBoundScopeSupplier strictScope() {
        return ScopeSupplier.strict();
    }

    /** The runtime is asked for per call: it is made after this plugin, which it installs. */
    @Produces
    @Singleton
    Plugin namespaceHost(Instance<LocalManagementRuntime> runtime, SettingSource settingSource,
                         @All List<NamespacePurge> purges) {
        boolean users = HostSetting.persistence(settingSource) != Persistence.MEMORY;
        return new NamespaceHostPlugin(new StoredUserEmailResolver(() -> users ? runtime.get() : null), () -> purges);
    }
}
