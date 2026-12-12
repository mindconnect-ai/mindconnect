package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.ui.model.UiAppShell;
import ai.mindconnect.ui.model.UiMenu;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.ui.model.UiNode;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;

/**
 * The chat's own app shell, nested inside whatever shell the host provides:
 * the conversation history down the left, the agent and the session title
 * across the top, the conversation in the middle.
 *
 * <p>History entries are plain links to {@code /chat/sessions/{id}} rather
 * than dispatches. A conversation is a place you navigate to — the back
 * button, a bookmark and a middle-click all have to work, and a dispatch
 * that swaps the content without moving the URL breaks all three.
 */
public final class ChatShellComponent implements UiComponent {

    public static final String ID = "chat-app-shell";

    public static final String DIALOG_ID = "chat-dialog";

    private static final String MENU_ID = "chat-menu";

    private final List<ManagedSession> sessions;
    private final ManagedSession active;
    private final String agentName;
    private final UiNode content;
    private final java.util.Map<AgentId, String> agentIcons;
    private java.util.Set<SessionId> running = java.util.Set.of();
    private java.util.Set<SessionId> unseen = java.util.Set.of();
    private History history = History.CHAT;
    private java.util.Map<SessionId, List<ManagedSession>> branches = java.util.Map.of();

    /**
     * Where the history drawer leads. A feature that hosts its own type of
     * conversation in this page hands in its own, so the drawer never leads
     * out of the feature.
     *
     * @param title    the drawer's heading
     * @param newLabel the first entry's label
     * @param newChat  what the first entry does
     * @param href     the link of a conversation's row, by session id
     */
    public record History(String title, String newLabel, ai.mindconnect.ui.model.UiTrigger newChat,
                          java.util.function.Function<SessionId, String> href) {
        public static final History CHAT = new History("Chats", "New chat",
                trigger(on(ChatUiController.class).createSession(null)),
                id -> "/chat/sessions/" + id.value());

        public History {
            java.util.Objects.requireNonNull(title, "title");
            java.util.Objects.requireNonNull(newLabel, "newLabel");
            java.util.Objects.requireNonNull(newChat, "newChat");
            java.util.Objects.requireNonNull(href, "href");
        }
    }

    public ChatShellComponent withHistory(History history) {
        this.history = history == null ? History.CHAT : history;
        return this;
    }

    public ChatShellComponent(List<ManagedSession> sessions, ManagedSession active,
                              String agentName, UiNode content) {
        this(sessions, active, agentName, content, java.util.Map.of());
    }

    /**
     * @param agentIcons icon name per agent id; a session whose agent is
     *                   missing from the map gets the generic one
     */
    public ChatShellComponent(List<ManagedSession> sessions, ManagedSession active,
                              String agentName, UiNode content,
                              java.util.Map<AgentId, String> agentIcons) {
        this.sessions = sessions;
        this.active = active;
        this.agentName = agentName;
        this.content = content;
        this.agentIcons = agentIcons == null ? java.util.Map.of() : agentIcons;
    }

    /**
     * Conversations with a turn in flight on this server right now; the user
     * stream keeps the rows current after the render (see chat-ui.js).
     */
    public ChatShellComponent withActivity(java.util.Set<SessionId> running) {
        this.running = running == null ? java.util.Set.of() : running;
        return this;
    }

    /**
     * The chats branched off in the tree of the chat shown, by the chat each was branched off:
     * one "↳" row each, right after the row of that chat.
     */
    public ChatShellComponent withBranches(java.util.Map<SessionId, List<ManagedSession>> branches) {
        this.branches = branches == null ? java.util.Map.of() : branches;
        return this;
    }

    /** Row badges; chat-ui.js keys off the same words. */
    public static final String BADGE_NEEDS_APPROVAL = "needs approval";
    public static final String BADGE_NEEDS_INPUT = "needs input";
    public static final String BADGE_RUNNING = "running";
    public static final String BADGE_NEW = "new";

    /** Conversations started elsewhere that this browser has not opened yet. */
    public ChatShellComponent withUnseen(java.util.Set<SessionId> unseen) {
        this.unseen = unseen == null ? java.util.Set.of() : unseen;
        return this;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public UiAppShell render() {
        // Not fillViewport (min-height:100vh): below the host's header it would
        // push the composer off screen; the stylesheet stretches it instead.
        // No header: the conversation's own header names the chat.
        return UiAppShell.of(ID)
                .menu(menu())
                .content(content);
    }

    private UiMenu menu() {
        var menu = UiMenu.of(MENU_ID, history.title());
        menu.side(UiMenu.Side.LEFT);
        // A closed drawer: out of the flow, the chat is laid out like every other page.
        menu.mode(UiMenu.Mode.OVERLAY);
        menu.state(UiMenu.State.HIDDEN);
        menu.toggle(true);
        menu.item(UiMenuItem.of("chat-new", history.newLabel()).icon("add").onClick(history.newChat()));
        menu.item(UiMenuItem.divider());

        SessionId activeId = active == null ? null : active.id();
        java.util.Set<SessionId> shown = new java.util.HashSet<>();
        for (ManagedSession s : sessions) {
            row(menu, s, "", activeId, shown);
        }
        return menu;
    }

    /** The row of a chat, then the rows of the chats branched off it, each a step further in. */
    private void row(UiMenu menu, ManagedSession s, String indent, SessionId activeId,
                     java.util.Set<SessionId> shown) {
        SessionId id = s.id();
        if (!shown.add(id)) return;
        String label = indent + s.title().filter(title -> !title.isBlank()).orElse("New chat");
        menu.item(UiMenuItem.link("chat-" + id.value(), label, history.href().apply(id))
                .icon(iconFor(s))
                .badge(badge(s, running, unseen))
                .selected(id.equals(activeId)));
        for (ManagedSession branch : branches.getOrDefault(id, List.of())) {
            row(menu, branch, indent.isEmpty() ? "\u21b3 " : "\u2003" + indent, activeId, shown);
        }
    }

    /** What a row says in place of its age, most urgent first. */
    static String badge(ManagedSession s, java.util.Set<SessionId> running, java.util.Set<SessionId> unseen) {
        SessionId id = s.id();
        if (s.status() == SessionStatus.NEEDS_APPROVAL) return BADGE_NEEDS_APPROVAL;
        if (s.status() == SessionStatus.NEEDS_INPUT) return BADGE_NEEDS_INPUT;
        if (running.contains(id) || s.status() == SessionStatus.BUSY) return BADGE_RUNNING;
        if (unseen.contains(id)) return BADGE_NEW;
        return ago(s.createdAt());
    }

    private String iconFor(ManagedSession s) {
        String icon = s.agentId().map(id -> agentIcons.get(id)).orElse(null);
        return icon == null ? ChatAgent.DEFAULT_ICON : icon;
    }

    private static String ago(Instant when) {
        if (when == null) return "";
        long minutes = Duration.between(when, Instant.now()).toMinutes();
        if (minutes < 60) return Math.max(minutes, 1) + "m";
        long hours = minutes / 60;
        if (hours < 24) return hours + "h";
        return (hours / 24) + "d";
    }
}
