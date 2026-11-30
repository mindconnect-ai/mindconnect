package ai.mindconnect.agent.command;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.api.domain.Session;

/**
 * What a command works with: the runtime of this call, the home, the directory the call was made
 * in, and stdout, which a turn writes its answer to while it comes in text mode.
 *
 * @param backgroundWait how long {@code ask} and {@code resume} wait for the session tree to rest
 *                       once their turn has stopped; {@code null} for no limit
 */
record CommandContext(ManagementRuntime runtime, Path home, Path workingDirectory, boolean json, PrintStream out,
                      Duration backgroundWait) {

    /** @throws CommandException if there is no such session */
    ManagedSession managedSession(String id) {
        return runtime.sessionManagement().find(SessionId.of(id))
                .orElseThrow(() -> noSession(id));
    }

    /** The runtime's own view of the session, which turns are started in. */
    Session session(String id) {
        return runtime.sessionRuntime().sessionService().find(SessionId.of(id))
                .orElseThrow(() -> noSession(id));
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
        return new LocalAgentResolver(home, runtime.agentManagement());
    }

    private static CommandException noSession(String id) {
        return CommandException.of(ExitCode.NOT_FOUND, "There is no session " + id);
    }
}
