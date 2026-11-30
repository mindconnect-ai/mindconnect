package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.ui.model.UiAppShell;
import ai.mindconnect.ui.model.UiMenu;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.chatui.ui.controller.ChatUiController;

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

    /** The header's burger targets the menu by id. */
    private static final String MENU_ID = "chat-menu";

    private final List<ManagedSession> sessions;
    private final ManagedSession active;
    private final String agentName;
    private final UiNode content;
    private final java.util.Map<AgentId, String> agentIcons;
    private java.util.Set<SessionId> running = java.util.Set.of();
    private java.util.Set<SessionId> unseen = java.util.Set.of();
    private History history = History.CHAT;

    /**
     * Where the history drawer leads: its title, the entry that starts a new
     * conversation, and the link of each row. The chat's own is {@link #CHAT};
     * a feature that hosts conversations of its own type in this page — a
     * builder — hands in one that starts and opens conversations on its own
     * URLs, so the drawer never leads out of the feature.
     *
     * @param title    the drawer's heading
     * @param newLabel the first entry's label
     * @param newChat  what the first entry does
     * @param href     the link of a conversation's row, by session id
     */
    public record History(String title, String newLabel, ai.mindconnect.ui.model.UiTrigger newChat,
                          java.util.function.Function<SessionId, String> href) {
        /** The chat's own: "New chat" starts one, a row opens {@code /chat/sessions/{id}}. */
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

    /** The drawer's links, when the page is not the chat's own — see {@link History}. */
    public ChatShellComponent withHistory(History history) {
        this.history = history == null ? History.CHAT : history;
        return this;
    }

    public ChatShellComponent(List<ManagedSession> sessions, ManagedSession active,
                              String agentName, UiNode content) {
        this(sessions, active, agentName, content, java.util.Map.of());
    }

    /**
     * @param agentIcons icon name per agent-definition id, so a history row
     *                   can wear the icon of the agent whose conversation it
     *                   is. A session whose agent is missing from the map —
     *                   an inline session agent, a deleted definition — falls
     *                   back to the generic one.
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
     * Which conversations have a turn in flight on this server right now, so
     * their rows say so instead of showing their age. That a conversation
     * waits for an approval or an answer is its status, as the session list
     * keeps it. The server renders the current state; the user stream keeps
     * it current after that (see chat-ui.js).
     */
    public ChatShellComponent withActivity(java.util.Set<SessionId> running) {
        this.running = running == null ? java.util.Set.of() : running;
        return this;
    }

    /** The row badge of a chat with a tool call that waits for an approval — the words chat-ui.js keys off. */
    public static final String BADGE_NEEDS_APPROVAL = "needs approval";
    /** The row badge of a chat that asked the user something and waits for the answer — the words chat-ui.js keys off. */
    public static final String BADGE_NEEDS_INPUT = "needs input";
    /** The row badge of a chat with a turn in flight. */
    public static final String BADGE_RUNNING = "running";
    /** The row badge of a chat started elsewhere that this browser has not had on screen yet. */
    public static final String BADGE_NEW = "new";

    /**
     * Which conversations were started elsewhere — in another tab, over the
     * REST API — since this browser began, and have not been opened here.
     * Their rows say {@value #BADGE_NEW} until they are.
     */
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
        // Not fillViewport: that is min-height:100vh, which is right for a
        // top-level shell and wrong for one that starts below the host's own
        // header — it would push the composer exactly that far off screen.
        // The stylesheet stretches it to its parent instead.
        // No header. The chat used to render its own app-shell header — agent
        // name, session title, overflow — inside the host's, so the screen
        // carried two title bars where every other one carries a single list
        // header. The conversation's own header does that job now, and the
        // shell is left doing the one thing only it can: positioning the
        // history drawer over the content.
        return UiAppShell.of(ID)
                .menu(menu())
                .content(content);
    }

    /** New chat on top, then the conversations, newest first. */
    private UiMenu menu() {
        var menu = UiMenu.of(MENU_ID, history.title());
        menu.side(UiMenu.Side.LEFT);
        // Collapsible and open by default: the history is the point of the
        // sidebar, but a wide conversation should be able to reclaim it.
        // A drawer, closed. The history is something you go and get, not
        // something that stands beside the conversation taking a third of the
        // width — and with it out of the flow the chat is laid out exactly
        // like every other page: nav, content, nothing else.
        menu.mode(UiMenu.Mode.OVERLAY);
        menu.state(UiMenu.State.HIDDEN);
        menu.toggle(true);
        menu.item(UiMenuItem.of("chat-new", history.newLabel()).icon("add").onClick(history.newChat()));
        menu.item(UiMenuItem.divider());

        SessionId activeId = active == null ? null : active.id();
        for (ManagedSession s : sessions) {
            SessionId id = s.id();
            String label = s.title() != null && !s.title().isBlank() ? s.title() : "New chat";
            String badge = badge(s, running, unseen);
            menu.item(UiMenuItem.link("chat-" + id.value(), label, history.href().apply(id))
                    .icon(iconFor(s))
                    .badge(badge)
                    .selected(id.equals(activeId)));
        }
        return menu;
    }

    /**
     * What a row says in place of its age, most urgent first: an approval is
     * waited for, an answer is waited for, a turn is in flight, the chat has
     * not been opened here yet.
     */
    static String badge(ManagedSession s, java.util.Set<SessionId> running, java.util.Set<SessionId> unseen) {
        SessionId id = s.id();
        if (s.status() == ManagedSession.Status.NEEDS_APPROVAL) return BADGE_NEEDS_APPROVAL;
        if (s.status() == ManagedSession.Status.NEEDS_INPUT) return BADGE_NEEDS_INPUT;
        if (running.contains(id) || s.status() == ManagedSession.Status.BUSY) return BADGE_RUNNING;
        if (unseen.contains(id)) return BADGE_NEW;
        return ago(s.createdAt());
    }

    /** The icon of the agent this conversation belongs to, or the generic one. */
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
