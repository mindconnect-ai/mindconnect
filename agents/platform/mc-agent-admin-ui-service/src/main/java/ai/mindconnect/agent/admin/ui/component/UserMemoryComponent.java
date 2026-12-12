package ai.mindconnect.agent.admin.ui.component;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiText;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * What agents remember about users across chats, shared by the profile's
 * Memory tab, the admin's page and an agent's page.
 */
public final class UserMemoryComponent {

    public static final String PROFILE_TABLE_ID = "profile-memory-table";
    public static final String ADMIN_TABLE_ID = "admin-memory-table";
    public static final String AGENT_TABLE_ID = "agent-memory-table";
    public static final String DIALOG_ID = "memory-entry-dialog";

    /** How the memory column names the user's own memory, which every agent shares. */
    static final String SHARED = "Shared by all agents";

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    private UserMemoryComponent() {}

    /**
     * {@code GET <api>/{id}} opens an entry, {@code DELETE} removes it;
     * {@code withUser} adds the user column the admin's page needs, and with it
     * the user to the row id ({@link Row}); without it the table is one user's
     * own and its rows name only agent and entry ({@link OwnRow}).
     */
    public static UiTable table(String id, String api, List<MemoryEntry> entries,
                                Function<AgentId, String> agentName, boolean withUser) {
        return table(id, api, entries, agentName, withUser, "");
    }

    /** {@code actionQuery} tells the controller which table a delete redraws. */
    public static UiTable table(String id, String api, List<MemoryEntry> entries,
                                Function<AgentId, String> agentName, boolean withUser, String actionQuery) {
        String query = actionQuery == null ? "" : actionQuery;
        UiTable table = UiTable.of(id, "Memory (" + entries.size() + ")").stackOnMobile(true).icon("brain");
        if (withUser) table.column(UiTable.Column.text("user", "User"));
        table.column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("type", "Type"))
                .column(UiTable.Column.text("memory", "Memory"))
                .column(UiTable.Column.text("description", "Description"))
                .column(UiTable.Column.text("updated", "Updated"))
                .rowAction(UiAction.secondary("view", "View").icon("eye").dispatch("GET", api + "/{id}"))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this memory? The agents will no longer know it.")
                        .dispatch("DELETE", api + "/{id}" + query));
        for (MemoryEntry entry : entries) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", withUser ? Row.of(entry).id() : OwnRow.of(entry).id());
            if (withUser) row.put("user", entry.userId().value());
            row.put("name", entry.name());
            row.put("type", entry.type().wireName());
            row.put("memory", memoryLabel(entry, agentName));
            row.put("description", entry.description());
            row.put("updated", time(entry.updatedAt()));
            table.row(row);
        }
        return table;
    }

    public static UiText profileHelp() {
        return UiText.of("profile-memory-help",
                "What agents have remembered about you across chats: facts about you, how you like things "
                + "done, ongoing work. Agents with the memory tools write it themselves, and see it in every "
                + "chat — the shared memory all of them, an agent's own memory only that agent. Delete an "
                + "entry that is wrong or that you do not want kept; you can also ask an agent to forget it.");
    }

    /** One entry in full, for the dialog. */
    public static UiNode detail(MemoryEntry entry, Function<AgentId, String> agentName) {
        UiDetail fieldDetail = UiDetail.of("memory-entry-fields", entry.name()).icon("brain")
                .field(UiField.text("user", "User", entry.userId().value()))
                .field(UiField.text("memory", "Memory", memoryLabel(entry, agentName)))
                .field(UiField.text("type", "Type", entry.type().wireName()))
                .field(UiField.text("description", "Description", entry.description()))
                .field(UiField.text("created", "Created", time(entry.createdAt())))
                .field(UiField.text("updated", "Updated", time(entry.updatedAt())))
                .field(UiField.text("source", "Written in session",
                        entry.sourceSessionId() == null ? "—" : entry.sourceSessionId().value()));
        return UiStack.of("memory-entry").gap(16)
                .child(fieldDetail)
                .child(UiMarkdown.of("memory-entry-content", hardBreaks(entry.content())));
    }

    /** {@code body} as the entry dialog over the page, in place of one open already. */
    public static UiPatch dialog(String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    /** The name of an agent by its id; null where there is none, and for every id without {@code agentManagement}. */
    public static Function<AgentId, String> agentNames(AgentManagement agentManagement) {
        if (agentManagement == null) return id -> null;
        return id -> {
            try {
                return agentManagement.findAgentById(id)
                        .map(agent -> agent.definition().name()).orElse(null);
            } catch (RuntimeException e) {
                return null;   // a name is a nicety; the id stands in
            }
        };
    }

    /** Entries are written like notes, and Markdown would run single line breaks together. */
    static String hardBreaks(String text) {
        return text == null ? "" : text.replaceAll("(?<!\n)\n(?!\n)", "  \n");
    }

    static String memoryLabel(MemoryEntry entry, Function<AgentId, String> agentName) {
        if (entry.shared()) return SHARED;
        String name = agentName == null ? null : agentName.apply(entry.agentId());
        return "Agent: " + (name == null || name.isBlank() ? entry.agentId().value() : name);
    }

    private static String time(Instant instant) {
        return instant == null ? "—" : TIME.format(instant);
    }

    /**
     * An entry of the signed-in user's own memory as one URL-safe row id
     * ({@code agentId} null for the shared memory): whose entry it is, is who
     * asks, so the user is not part of it.
     */
    public record OwnRow(AgentId agentId, String name) {

        public static OwnRow of(MemoryEntry entry) {
            return new OwnRow(entry.agentId(), entry.name());
        }

        public String id() {
            return encode((agentId == null ? "" : agentId.value()) + "\n" + name);
        }

        /** Empty for a token that is not one of ours. */
        public static Optional<OwnRow> parse(String id) {
            return decode(id, 2).filter(parts -> !parts[1].isBlank())
                    .map(parts -> new OwnRow(parts[0].isEmpty() ? null : AgentId.of(parts[0]), parts[1]));
        }
    }

    /** No separator character is safe in the parts of a row id, Base64url is. */
    private static String encode(String raw) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /** The {@code count} lines of a row id; empty for one that is not ours. */
    private static Optional<String[]> decode(String id, int count) {
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(id), StandardCharsets.UTF_8).split("\n", -1);
            return parts.length == count ? Optional.of(parts) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * An entry's address, the user included, as one URL-safe row id ({@code agentId} null for the
     * shared memory): no separator character is safe in the parts, Base64url is.
     */
    public record Row(UserId userId, AgentId agentId, String name) {

        public static Row of(MemoryEntry entry) {
            return new Row(entry.userId(), entry.agentId(), entry.name());
        }

        public String id() {
            return encode(userId.value() + "\n" + (agentId == null ? "" : agentId.value()) + "\n" + name);
        }

        /** Empty for a token that is not one of ours. */
        public static Optional<Row> parse(String id) {
            return decode(id, 3).filter(parts -> !parts[0].isBlank() && !parts[2].isBlank())
                    .map(parts -> new Row(UserId.of(parts[0]),
                            parts[1].isEmpty() ? null : AgentId.of(parts[1]), parts[2]));
        }
    }
}
