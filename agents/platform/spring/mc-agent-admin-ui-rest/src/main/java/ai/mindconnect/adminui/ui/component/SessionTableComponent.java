package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.adminui.ui.controller.AgentUiController;
import ai.mindconnect.adminui.ui.controller.SessionUsageUiController;
import ai.mindconnect.chatui.ui.controller.ChatUiController;

import static ai.mindconnect.ui.mvc.UiActions.ROW_ID;
import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiTable;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import ai.mindconnect.agent.SessionId;

/**
 * Tabular view of an agent's chat sessions with Open / Usage / Delete row
 * actions and the header actions "New Session" and "Usage of all sessions". The session list is read
 * from the {@link SessionManagement} at render time so it stays
 * current after deletes.
 */
public final class SessionTableComponent implements UiComponent {

    private static final DateTimeFormatter DT_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final AgentId agent;
    private final String userId;
    private final SessionManagement sessionManagement;
    private final SessionId selectedSessionId;

    public SessionTableComponent(AgentId agent, String userId, SessionManagement sessionManagement) {
        this(agent, userId, sessionManagement, null);
    }

    public SessionTableComponent(AgentId agent, String userId, SessionManagement sessionManagement,
                                  SessionId selectedSessionId) {
        this.agent = agent;
        this.userId = userId;
        this.sessionManagement = sessionManagement;
        this.selectedSessionId = selectedSessionId;
    }

    @Override
    public String id() {
        return "session-table-" + agent.value();
    }

    @Override
    public UiTable render() {
        // The user's sessions that were opened with this stored agent.
        List<ManagedSession> ofAgent = sessionManagement.list(UserId.of(userId), agent);

        var table = UiTable.of(id(), "Sessions").stackOnMobile(true)
                .action(UiAction.primary("new-session", "New Session").icon("add")
                        .onClick(trigger(on(ChatUiController.class).startSession(agent.value(), null))))
                // Usage and cost on a click, never per row: counting reads every message of a session.
                .action(UiAction.secondary("sessions-usage", "Usage of all sessions").icon("coins")
                        .onClick(trigger(on(SessionUsageUiController.class).agentUsage(agent.value(), null))))
                .column(UiTable.Column.text("title", "Title").asSortable())
                .column(UiTable.Column.text("status", "Status"))
                .column(UiTable.Column.text("userId", "User"))
                .column(UiTable.Column.date("startedAt", "Started").asSortable())
                .rowAction(UiAction.secondary("open", "Open").icon("show")
                        .onClick(trigger(on(ChatUiController.class).getSession(ROW_ID.toString(), null))))
                .rowAction(UiAction.secondary("usage", "Usage").icon("coins")
                        .onClick(trigger(on(SessionUsageUiController.class).sessionUsage(ROW_ID.toString(), true))))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this session?")
                        .onClick(trigger(on(AgentUiController.class)
                                .deleteSession(agent.value(), ROW_ID.toString(), null))));

        for (ManagedSession session : ofAgent) {
            table.row(Map.of(
                "id",        session.id().value(),
                "title",     session.title().orElse("(untitled)"),
                "status",    status(session.status()),
                "userId",    session.userId() != null ? session.userId().value() : "",
                "startedAt", session.createdAt() != null ? DT_FMT.format(session.createdAt()) : ""
            ));
        }
        if (selectedSessionId != null) table.selectedRow(selectedSessionId.value());
        return table;
    }

    /** What the status column says: plainly that the session waits for someone, else the status as it is named. */
    static String status(ManagedSession.Status status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case NEEDS_APPROVAL -> "Needs approval";
            case NEEDS_INPUT -> "Needs input";
            case IDLE, BUSY -> status.name();
        };
    }
}
