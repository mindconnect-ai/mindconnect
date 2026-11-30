package ai.mindconnect.agent.command;

import java.io.PrintStream;
import java.nio.file.Path;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.api.domain.Session;

/**
 * What a command works with: the runtime of this call, the home, the directory the call was made
 * in, and stdout, which a turn writes its answer to while it comes in text mode.
 */
record CommandContext(ManagementRuntime runtime, Path home, Path workingDirectory, boolean json, PrintStream out) {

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

    private static CommandException noSession(String id) {
        return CommandException.of(ExitCode.NOT_FOUND, "There is no session " + id);
    }
}
