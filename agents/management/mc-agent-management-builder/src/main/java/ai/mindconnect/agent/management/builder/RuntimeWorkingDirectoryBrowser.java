package ai.mindconnect.agent.management.builder;

import java.nio.file.Path;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.domain.WorkingDirectoryListing;
import ai.mindconnect.agent.management.port.in.WorkingDirectoryBrowser;
import ai.mindconnect.agent.scope.Scope;

/**
 * The {@link WorkingDirectoryBrowser} a {@link RuntimeScopedManagement} hands out: the registry's
 * {@link WorkingDirBrowser} — one over its {@link WorkingDirPolicy} where it has no browser, an unrestricted one
 * where it has neither — asked for the scope's user, in the scope, since a per-user root is found under the
 * namespace's homes.
 */
final class RuntimeWorkingDirectoryBrowser implements WorkingDirectoryBrowser {

    private final PluginManagementRuntime runtime;
    private final Supplier<Scope> scope;

    RuntimeWorkingDirectoryBrowser(PluginManagementRuntime runtime, Supplier<Scope> scope) {
        this.runtime = runtime;
        this.scope = scope;
    }

    @Override
    public boolean allowsChoice() {
        return runtime.callIn(scope.get(), () -> runtime.find(WorkingDirPolicy.class)
                .map(WorkingDirPolicy::allowsChoice).orElse(true));
    }

    @Override
    public WorkingDirectoryListing list(String path) {
        Scope where = scope.get();
        return runtime.callIn(where, () -> browser().list(userOf(where), path));
    }

    @Override
    public Path create(String parent, String name) {
        Scope where = scope.get();
        return runtime.callIn(where, () -> browser().create(userOf(where), parent, name));
    }

    private WorkingDirBrowser browser() {
        return runtime.find(WorkingDirBrowser.class)
                .orElseGet(() -> new WorkingDirBrowser(runtime.find(WorkingDirPolicy.class).orElse(null)));
    }

    /** The scope's user as the browser names them; none for a scope that runs for the system. */
    private static String userOf(Scope where) {
        return where.userIfAny().map(UserId::value).orElse(null);
    }
}
