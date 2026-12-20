package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.chat.ui.route.ChatSessionRoutes;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.ui.model.UiAppShell;
import ai.mindconnect.ui.model.UiMenu;
import ai.mindconnect.ui.model.UiMenuItem;

import ai.mindconnect.ui.model.UiNode;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;

/**
 * Chat UI: the chat's app shell — the history drawer of linked chats, the agent and title across the top,
 * the conversation in the middle.
 */
public final class ChatShellComponent implements UiComponent {

    public static final String ID = "chat-app-shell";

    public static final String DIALOG_ID = "chat-dialog";

    public static UiAppShell empty() {
        var invitation = ai.mindconnect.ui.model.UiList.of("chat-empty", null);
        invitation.item(ai.mindconnect.ui.model.UiList.Item
                .of("chat-empty-hint", "No conversations yet")
                .description("Start one and pick a model and tools from the composer."));
        invitation.action(ai.mindconnect.ui.model.UiAction.primary("start-first", "New chat").icon("add")
                .onClick(ChatSessionRoutes.createSession()));
        return new ChatShellComponent(List.of(), null, "Chat", invitation).render();
    }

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
    private boolean hostedHistory;

    public record History(String title, String newLabel, ai.mindconnect.ui.model.UiTrigger newChat,
                          java.util.function.Function<SessionId, String> href) {
        public static final History CHAT = new History("Chats", "New chat",
                ChatSessionRoutes.createSession(),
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

    public ChatShellComponent(List<ManagedSession> sessions, ManagedSession active,
                              String agentName, UiNode content,
                              java.util.Map<AgentId, String> agentIcons) {
        this.sessions = sessions;
        this.active = active;
        this.agentName = agentName;
        this.content = content;
        this.agentIcons = agentIcons == null ? java.util.Map.of() : agentIcons;
    }

    public ChatShellComponent withHostedHistory(boolean hostedHistory) {
        this.hostedHistory = hostedHistory;
        return this;
    }

    /** A person's chat in a host that lists the chats itself has its history there, not in a drawer. */
    public static boolean historyInHost(ChatHost chatHost, ManagedSession session) {
        return chatHost.showsChatHistory() && ManagedSession.CHAT.equals(session.type());
    }

    public ChatShellComponent withActivity(java.util.Set<SessionId> running) {
        this.running = running == null ? java.util.Set.of() : running;
        return this;
    }

    public ChatShellComponent withBranches(java.util.Map<SessionId, List<ManagedSession>> branches) {
        this.branches = branches == null ? java.util.Map.of() : branches;
        return this;
    }

    public static final String BADGE_NEEDS_APPROVAL = "needs approval";
    public static final String BADGE_NEEDS_INPUT = "needs input";
    public static final String BADGE_RUNNING = "running";
    public static final String BADGE_NEW = "new";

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
        UiAppShell shell = UiAppShell.of(ID).content(content);
        return hostedHistory ? shell : shell.menu(menu());
    }

    public UiMenuItem newChat() {
        return UiMenuItem.of("chat-new", history.newLabel()).icon("add").onClick(history.newChat());
    }

    public List<UiMenuItem> rows() {
        List<UiMenuItem> rows = new java.util.ArrayList<>();
        SessionId activeId = active == null ? null : active.id();
        java.util.Set<SessionId> shown = new java.util.HashSet<>();
        java.util.Map<String, List<UiMenuItem>> sections = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<UiMenuItem> recent = new java.util.ArrayList<>();
        for (ManagedSession s : sessions) {
            List<UiMenuItem> filed = ChatSection.of(s)
                    .map(name -> sections.computeIfAbsent(name, n -> new java.util.ArrayList<>()))
                    .orElse(recent);
            row(filed, s, "", activeId, shown);
        }
        sections.forEach((name, filed) -> rows.add(section(name, filed)));
        rows.addAll(recent);
        return rows;
    }

    /** Open as it arrives: which sections a person folded shut is theirs to keep, in the browser. */
    private static UiMenuItem section(String name, List<UiMenuItem> filed) {
        return UiMenuItem.group(ChatSection.id(name), name, filed.toArray(UiMenuItem[]::new))
                .icon("folder").open(true);
    }

    private UiMenu menu() {
        var menu = UiMenu.of(MENU_ID, history.title());
        menu.side(UiMenu.Side.LEFT);
        menu.mode(UiMenu.Mode.OVERLAY);
        menu.state(UiMenu.State.HIDDEN);
        menu.toggle(true);
        menu.item(newChat());
        menu.item(UiMenuItem.divider());
        rows().forEach(menu::item);
        return menu;
    }

    private void row(List<UiMenuItem> rows, ManagedSession s, String indent, SessionId activeId,
                     java.util.Set<SessionId> shown) {
        SessionId id = s.id();
        if (!shown.add(id)) return;
        String label = indent + s.title().filter(title -> !title.isBlank()).orElse("New chat");
        rows.add(UiMenuItem.link("chat-" + id.value(), label, history.href().apply(id))
                .icon(iconFor(s))
                .badge(badge(s, running, unseen))
                .selected(id.equals(activeId)));
        for (ManagedSession branch : branches.getOrDefault(id, List.of())) {
            row(rows, branch, indent.isEmpty() ? "\u21b3 " : "\u2003" + indent, activeId, shown);
        }
    }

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
