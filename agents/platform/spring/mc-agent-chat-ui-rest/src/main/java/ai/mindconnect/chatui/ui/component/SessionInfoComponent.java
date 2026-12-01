package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiLink;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * A read-only key/value list of a session's metadata with the host's link
 * back to the agent.
 */
public final class SessionInfoComponent implements UiComponent {

    private static final DateTimeFormatter STARTED_AT_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final ManagedSession session;
    private final ManagedAgent agent;

    private ai.mindconnect.chatui.ui.ChatHostLinks hostLinks =
            ai.mindconnect.chatui.ui.ChatHostLinks.NONE;

    public SessionInfoComponent withHostLinks(ai.mindconnect.chatui.ui.ChatHostLinks links) {
        this.hostLinks = links == null ? ai.mindconnect.chatui.ui.ChatHostLinks.NONE : links;
        return this;
    }

    /** A link when the host offers one, otherwise the bare config name. */
    private UiLink llmConfigLink() {
        String href = hostLinks.llmConfigHref(ChatAgent.model(agent));
        return UiLink.of("llmConfigName",
                href == null ? "" : href,
                ChatAgent.model(agent));
    }

    public SessionInfoComponent(ManagedSession session, ManagedAgent agent) {
        this.session = session;
        this.agent = agent;
    }

    @Override
    public String id() {
        return "session-info-" + session.id().value();
    }

    @Override
    public UiDetail render() {
        return UiDetail.of(id(), "Session Info")
                .field(UiField.text("sessionId", "Session ID", session.id().value()))
                .field(UiField.text("agent",     "Agent",      agent.definition().name()))
                .link(llmConfigLink())
                .field(UiField.text("status",    "Status",
                        session.status() != null ? session.status().name() : ""))
                .field(UiField.text("userId",    "User",       session.userId() == null ? null : session.userId().value()))
                .field(UiField.text("startedAt", "Started",
                        session.createdAt() != null
                                ? STARTED_AT_FMT.format(session.createdAt())
                                : ""))
                .field(UiField.text("title",     "Title",      session.title().orElse(null)))
                .link(backLink());
    }

    /** The host's way back, or an inert entry when it offers none. */
    private UiLink backLink() {
        String href = hostLinks.backHref(ChatAgent.id(agent), session.id());
        return href == null
                ? UiLink.of("back", "", "")
                : UiLink.of("back", href, "← Back to Agent");
    }
}
