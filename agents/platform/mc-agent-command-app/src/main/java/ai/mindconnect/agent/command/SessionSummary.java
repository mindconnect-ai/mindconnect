package ai.mindconnect.agent.command;

import java.util.Locale;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;

/**
 * A session as the session commands print it.
 *
 * @param title    {@code null} until one is given
 * @param agent    the name of the agent it runs on now
 * @param parentId the session it stands under; {@code null} at the top
 */
record SessionSummary(String id, String title, String status, String agent, String workingDirectory,
                      String parentId, String createdAt) {

    static SessionSummary of(ManagedSession session, SessionManagement sessionManagement) {
        return new SessionSummary(session.id().value(), session.title().orElse(null),
                session.status().name().toLowerCase(Locale.ROOT),
                sessionManagement.findAgent(session.id()).map(AgentDefinition::name).orElse(null),
                session.directories().workingDirectory().map(String::valueOf).orElse(null),
                session.parentId().map(SessionId::value).orElse(null),
                String.valueOf(session.createdAt()));
    }

    /** One line of {@code mc session list}. */
    String line() {
        return id + "  " + status + "  " + agent + "  " + (title == null ? "-" : title);
    }

    /** What {@code mc session show} prints. */
    String lines() {
        String separator = System.lineSeparator();
        return "session: " + id + separator
                + "title: " + (title == null ? "-" : title) + separator
                + "status: " + status + separator
                + "agent: " + agent + separator
                + "directory: " + workingDirectory + separator
                + (parentId == null ? "" : "parent: " + parentId + separator)
                + "created: " + createdAt;
    }
}
