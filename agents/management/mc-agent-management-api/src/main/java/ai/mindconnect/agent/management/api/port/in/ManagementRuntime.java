package ai.mindconnect.agent.management.api.port.in;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.api.port.in.SessionEventListener;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.in.Subscription;

/**
 * Sessions with their turns, and the agents and sessions an installation keeps, as one piece a
 * program holds. {@code ManagementRuntimeBuilder} and {@code LocalManagementRuntimeBuilder} of
 * {@code mc-agent-management-builder} put one together in the process.
 *
 * <p>Sessions are opened and worked in through {@link #sessionRuntime()}; they are listed, renamed
 * and deleted through {@link #sessionManagement()}, which sees the same sessions.
 */
public interface ManagementRuntime extends AutoCloseable {

    SessionRuntime sessionRuntime();

    AgentManagement agentManagement();

    SessionManagement sessionManagement();

    /**
     * Hears every event of every session of {@code user} until the subscription is closed: of the
     * sessions open now, of those opened later and of their sub-agents' sessions. Each event names the
     * session it happened in. Told from now on, on a thread of its own, in the order things happened;
     * a listener in another process hears nothing.
     */
    Subscription subscribe(UserId user, SessionEventListener listener);

    /** Stops what runs the turns and lets go of what the runtime holds; turns that are running are not waited for. */
    @Override
    void close();
}
