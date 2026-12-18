package ai.mindconnect.agent.command;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * What a command works with: the runtime of this call, the home, the directory the call was made
 * in, and stdout, which a turn writes its answer to while it comes in text mode.
 *
 * @param registry       the registry the runtime is installed in: what a command asks beyond the
 *                       runtime's own verbs it asks the services there
 * @param defaultModel   the config an agent runs on when its file names none, the built-in agent's
 * @param backgroundWait how long {@code ask} and {@code resume} wait for the session tree to rest
 *                       once their turn has stopped; {@code null} for no limit
 */
record CommandContext(LocalManagementRuntime runtime, PluginRegistry registry, String defaultModel, Path home,
                      Path workingDirectory, boolean json, PrintStream out, Duration backgroundWait) {

    /** @throws CommandException if there is no such session */
    ManagedSession managedSession(String id) {
        return management().sessionManagement().getSession(session(id).id());
    }

    /** The runtime in the namespace {@code local}, the one a command works in. */
    ManagementRuntime management() {
        return runtime.in(Scope.local());
    }

    /**
     * The runtime's own view of the session, which turns are started in.
     *
     * @throws CommandException if there is no such session: the one place a command learns it
     */
    Session session(String id) {
        return sessionService().findSession(SessionId.of(id))
                .orElseThrow(() -> noSession(id));
    }

    /** What waits in a session, whether its tree rests, the turn it has not ended: more than the runtime says. */
    TurnService turnService() {
        return registry.get(TurnService.class);
    }

    /** A session that may not exist, and what it used. */
    SessionService sessionService() {
        return registry.get(SessionService.class);
    }

    /**
     * The directory {@code --dir} names, relative to the directory of the call; that one for {@code null}.
     *
     * @throws CommandException if there is no such directory
     */
    Path directory(String given) {
        try {
            return Path.of(WorkingDirPolicy.unrestricted().validateRelativeTo(given == null ? "." : given,
                    workingDirectory));
        } catch (IllegalArgumentException e) {
            throw CommandException.of(ExitCode.WRONG_CALL, e.getMessage());
        }
    }

    /** Where the agents a session can be opened with are found: one lookup for {@code session open} and {@code agent}. */
    LocalAgentResolver agents() {
        return new LocalAgentResolver(home, management().agentManagement(), defaultModel);
    }

    private static CommandException noSession(String id) {
        return CommandException.of(ExitCode.NOT_FOUND, "There is no session " + id);
    }
}
