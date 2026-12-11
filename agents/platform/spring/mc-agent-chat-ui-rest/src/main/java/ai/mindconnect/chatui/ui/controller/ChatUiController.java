package ai.mindconnect.chatui.ui.controller;

import java.util.Optional;
import ai.mindconnect.common.DomainException;
import java.nio.file.Path;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.chatui.service.TurnWatch;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.chatui.ui.SessionViewTextFormatter;
import ai.mindconnect.chatui.ui.component.MessageComponent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.chatui.service.SessionOwnership;
import ai.mindconnect.chatui.ui.component.ChatAgent;
import ai.mindconnect.chatui.ui.component.TaskCardComponent;
import ai.mindconnect.chatui.ui.component.InterruptionListComponent;
import ai.mindconnect.chatui.ui.page.ChatPage;
import ai.mindconnect.ui.model.UiAction;

import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import ai.mindconnect.agentrest.auth.CurrentUser;
import org.springframework.web.bind.annotation.*;
import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

import ai.mindconnect.chatui.ui.component.ToolPickerComponent;
import ai.mindconnect.chatui.ui.component.ToolPickerComponent.ToolState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.port.in.SessionService;

/** The chat's pages, dialogs and streaming turns under {@code /chat/api}. */
@RestController
@RequestMapping("/chat/api")
public class ChatUiController {

    private static final Logger log = LoggerFactory.getLogger(ChatUiController.class);

    private final ai.mindconnect.agent.management.directory.WorkingDirPolicy workingDirPolicy;
    /** Starts, cancels and answers turns of a chat. */
    private final ai.mindconnect.agentrest.service.SessionTurns sessionTurns;
    private final SessionService sessionService;
    private final ai.mindconnect.agentrest.service.ChatOpening chatOpener;
    private final AgentManagement agentManagement;
    private final SessionManagement sessionManagement;
    private final PluginRegistry registry;
    private final TodoListService todoListService;
    private final ObjectMapper objectMapper;
    private final LlmCallTraceRepository traceRepository;
    private final ai.mindconnect.chatui.service.ActiveStreams activeStreams;
    private final ai.mindconnect.chatui.service.SessionStreams sessionStreams;

    private final ai.mindconnect.agentrest.service.SessionFileService sessionFileService;
    /** {@link ai.mindconnect.chatui.ui.ChatHostLinks#NONE} in a standalone chat app. */
    private final ai.mindconnect.chatui.ui.ChatHostLinks hostLinks;
    private final ai.mindconnect.llm.management.port.in.LlmConfigService llmConfigService;
    private final ai.mindconnect.agent.tool.port.out.ToolRegistry toolRegistry;
    private final ai.mindconnect.agent.management.directory.WorkingDirBrowser dirBrowser;

    private final SessionOwnership ownership;

    private ai.mindconnect.common.env.EnvVarResolver environment = ai.mindconnect.common.env.EnvVarResolver.system();
    private String voicePath;
    private ai.mindconnect.chatui.ui.component.ConnectionChips connectionChips;

    public ChatUiController(ai.mindconnect.agent.management.directory.WorkingDirPolicy workingDirPolicy,
                             ai.mindconnect.agentrest.service.SessionTurns sessionTurns,
                             PluginRegistry registry,
                             ai.mindconnect.agentrest.service.ChatOpening chatOpener,
                             SessionManagement sessionManagement,
                             TodoListService todoListService,
                             ObjectMapper objectMapper,
                             LlmCallTraceRepository traceRepository,
                             ai.mindconnect.chatui.service.ActiveStreams activeStreams,
                             ai.mindconnect.chatui.service.SessionStreams sessionStreams,
                             ai.mindconnect.agentrest.service.SessionFileService sessionFileService,
                             org.springframework.beans.factory.ObjectProvider<ai.mindconnect.chatui.ui.ChatHostLinks> hostLinks,
                             ai.mindconnect.llm.management.port.in.LlmConfigService llmConfigService,
                             ai.mindconnect.agent.tool.port.out.ToolRegistry toolRegistry,
                             org.springframework.beans.factory.ObjectProvider<ai.mindconnect.agent.management.directory.WorkingDirBrowser> dirBrowser) {
        this.dirBrowser = dirBrowser.getIfAvailable(() ->
                new ai.mindconnect.agent.management.directory.WorkingDirBrowser(workingDirPolicy));
        this.workingDirPolicy = workingDirPolicy;
        this.sessionFileService = sessionFileService;
        this.sessionTurns = sessionTurns;
        this.registry = registry;
        this.sessionService = registry.get(SessionService.class);
        this.chatOpener = chatOpener;
        this.agentManagement = registry.get(AgentManagement.class);
        this.sessionManagement = sessionManagement;
        this.ownership = new SessionOwnership(registry);
        this.todoListService = todoListService;
        this.objectMapper = objectMapper;
        this.traceRepository = traceRepository;
        this.activeStreams = activeStreams;
        this.sessionStreams = sessionStreams;
        this.hostLinks = hostLinks.getIfAvailable(() -> ai.mindconnect.chatui.ui.ChatHostLinks.NONE);
        this.llmConfigService = llmConfigService;
        this.toolRegistry = toolRegistry;
        this.connectionChips = new ai.mindconnect.chatui.ui.component.ConnectionChips(toolRegistry,
                ai.mindconnect.chatui.ui.ChatConnections.NONE);
    }

    /**
     * Resolves the placeholders in a model the composer's chip shows. Set by method, not by constructor:
     * the constructor's parameter list is frozen by the architecture rules.
     */
    @org.springframework.beans.factory.annotation.Autowired
    void environment(org.springframework.beans.factory.ObjectProvider<ai.mindconnect.common.env.EnvVarResolver> environment) {
        this.environment = environment.getIfAvailable(ai.mindconnect.common.env.EnvVarResolver::system);
    }

    /**
     * Where the browser opens a voice conversation, while a voice module serves one; {@code null} hides the
     * composer's button. Set by method for the same reason as {@link #environment}.
     */
    @org.springframework.beans.factory.annotation.Autowired
    void voice(org.springframework.beans.factory.ObjectProvider<ai.mindconnect.agentrest.voice.BrowserVoiceEndpoint> voice) {
        ai.mindconnect.agentrest.voice.BrowserVoiceEndpoint endpoint = voice.getIfAvailable();
        this.voicePath = endpoint == null ? null : endpoint.path();
    }

    /**
     * The accounts the tools run on, as the host keeps them: chips in the Tools picker, the badge over
     * the composer. Set by method for the same reason; none on a host that keeps no accounts.
     */
    @org.springframework.beans.factory.annotation.Autowired
    void connections(org.springframework.beans.factory.ObjectProvider<ai.mindconnect.chatui.ui.ChatConnections> connections) {
        this.connectionChips = new ai.mindconnect.chatui.ui.component.ConnectionChips(toolRegistry,
                connections.getIfAvailable(() -> ai.mindconnect.chatui.ui.ChatConnections.NONE));
    }

    /**
     * Every chat a page listens to is watched, and its watch draws each of its turns — whoever started
     * it, wherever it is answered — and what any turn of its session tree asks
     * ({@link TurnWatch}).
     */
    @jakarta.annotation.PostConstruct
    void watchSessions() {
        var turnService = registry.get(TurnService.class);
        sessionStreams.watchWith(channelId -> SessionOwnership.sessionIdOf(channelId)
                .map(chat -> new TurnWatch(sessionService, turnService, chat, drawerOf(chat)))
                .orElse(null));
    }

    /** What the watch of a chat draws with, on the chat's stream; nothing where no page listens to it any more. */
    private TurnWatch.Drawer drawerOf(SessionId chat) {
        return new TurnWatch.Drawer() {
            @Override
            public TurnListener draw(TurnId turn, boolean late) {
                return drawTurn(chat, turn, late);
            }

            @Override
            public void asked(Interruption question) {
                publish(InterruptionListComponent.append(chat, interruptionCard(chat, question)));
            }

            @Override
            public void settled(Interruption question) {
                publish(InterruptionListComponent.remove(question));
            }

            @Override
            public void attached(org.springframework.web.servlet.mvc.method.annotation.SseEmitter page,
                                 List<Interruption> open) {
                UiPatch replacement = InterruptionListComponent.replace(chat, interruptionCards(chat, open));
                sessionStreams.find(SessionOwnership.channelOf(chat)).ifPresent(bus ->
                        publishPatch(json -> bus.publishTo(page, "patch", json), replacement));
            }

            @Override
            public void redraw() {
                if (sessionService.findSession(chat).isPresent()) {
                    publish(storedPage(chat).headerOnly());
                }
            }

            private void publish(UiPatch patch) {
                sessionStreams.find(SessionOwnership.channelOf(chat)).ifPresent(bus -> publishPatch(bus, patch));
            }
        };
    }

    /**
     * The chat ({@link ChatLanding}), or the empty state when the user has
     * none. Never a form: a chat is reconfigured from inside, not before.
     */
    @GetMapping({"", "/"})
    public ResponseEntity<UiPage> home(@CurrentUser UserId user) {
        var sessions = chats(userId(user));
        var latest = ChatLanding.pick(sessions, lastShownChat(), this::written)
                .flatMap(id -> ownedSession(id, user));
        if (latest.isEmpty()) {
            // A GET creates nothing: a prefetch or two tabs at once would each leave an empty chat behind.
            return ResponseEntity.ok(emptyShell());
        }
        return ResponseEntity.ok(shell(latest.get(), sessions));
    }

    /** A store that cannot say counts the chat as written. */
    private boolean written(ManagedSession chat) {
        try {
            return !sessionManagement.getMessages(chat.id()).isEmpty();
        } catch (RuntimeException e) {
            log.debug("Could not tell whether chat {} is empty: {}", chat.id(), e.toString());
            return true;
        }
    }

    private UiPage emptyShell() {
        var invitation = ai.mindconnect.ui.model.UiList.of("chat-empty", null);
        invitation.item(ai.mindconnect.ui.model.UiList.Item
                .of("chat-empty-hint", "No conversations yet")
                .description("Start one and pick a model and tools from the composer."));
        invitation.action(UiAction.primary("start-first", "New chat").icon("add")
                .onClick(trigger(on(ChatUiController.class).createSession(null))));

        var appShell = new ai.mindconnect.chatui.ui.component.ChatShellComponent(
                List.of(), null, "Chat", invitation).render();
        return UiPage.of("/chat", appShell);
    }

    @PostMapping("/sessions")
    public ResponseEntity<UiPage> createSession(@CurrentUser UserId user) {
        String userId = userId(user);
        var session = openDefaultChat(userId);
        log.info("New chat {}", SessionOwnership.idOf(session));
        return ResponseEntity.ok(
                shell(session, chats(userId)));
    }

    @GetMapping("/sessions/{sessionId}/settings")
    public ResponseEntity<UiPatch> settingsDialog(@PathVariable("sessionId") String sessionIdValue,
                                                  @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var session = sessionOpt.get();
        var effective = effective(session);
        AgentId agentId = boundAgentId(session);

        var form = new ai.mindconnect.chatui.ui.component.ChatSettingsComponent(
                sessionId, pickableConfigs(ChatAgent.model(effective)), selectableAgents(agentId),
                ChatAgent.model(effective), agentId, effective.definition().instructions()).render();

        return ResponseEntity.ok(openDialog(
                ai.mindconnect.chatui.ui.component.ChatSettingsComponent.TITLE, form));
    }

    /**
     * Redraws the form with the model and prompt that go with the pick, so the
     * dialog shows what Apply will do. Nothing is saved.
     */
    @PostMapping("/sessions/{sessionId}/settings/agent")
    public ResponseEntity<UiPatch> settingsAgentPicked(@PathVariable("sessionId") String sessionIdValue,
                                                       @RequestBody Map<String, Object> raw,
                                                       @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var session = sessionOpt.get();
        var body = new FormBody(raw == null ? Map.of() : raw);
        String agentId = body.str("agentId");
        ManagedAgent picked = agentId == null || agentId.isBlank() ? null
                : agentManagement.findAgentById(AgentId.of(agentId)).orElse(null);
        var effective = effective(session);
        AgentId bound = boundAgentId(session);
        var values = ai.mindconnect.chatui.ui.component.ChatSettingsComponent.valuesFor(picked, bound,
                new ai.mindconnect.chatui.ui.component.ChatSettingsComponent.Values(
                        ChatAgent.model(effective), effective.definition().instructions()),
                new ai.mindconnect.chatui.ui.component.ChatSettingsComponent.Values(
                        orKeep(body.str("llmConfigName"), ChatAgent.model(effective)),
                        orKeep(body.str("systemPrompt"), effective.definition().instructions())));
        var form = new ai.mindconnect.chatui.ui.component.ChatSettingsComponent(
                sessionId, pickableConfigs(values.llmConfigName()), selectableAgents(bound),
                values.llmConfigName(), ChatAgent.id(picked), values.systemPrompt());
        return ResponseEntity.ok(UiPatch.of().patch(UiPatch.Operation.replace(form.id(), form.render())));
    }

    /**
     * An agent takes over, with the model and the prompt below it where they differ from its own.
     * Tools are never written from here: a chat changing its model must not
     * lose what it switched on, and only a different agent drops them, since
     * its own tools are the point of switching.
     */
    @PostMapping("/sessions/{sessionId}/settings")
    public ResponseEntity<UiPage> applySettings(@PathVariable("sessionId") String sessionIdValue,
                                                @RequestBody Map<String, Object> raw,
                                                @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var session = sessionOpt.get();
        var body = new FormBody(raw);
        String agentId = body.str("agentId");

        var def = agentId == null || agentId.isBlank() ? null
                : agentManagement.findAgentById(AgentId.of(agentId))
                        .orElseThrow(() -> new IllegalArgumentException("No such agent: " + agentId));
        var applied = ai.mindconnect.chatui.ui.component.ChatSettingsComponent.applied(def, boundAgentId(session),
                effective(session), new ai.mindconnect.chatui.ui.component.ChatSettingsComponent.Values(
                        body.str("llmConfigName"), body.str("systemPrompt")));
        if (applied.switchTo() != null) {
            sessionManagement.useAgent(sessionId, applied.switchTo());
        }
        if (applied.changed() != null) {
            change(session, applied.changed(), applied.changed().definition());
        }
        var saved = sessionManagement.getSession(sessionId);
        return ResponseEntity.ok(shell(saved, chats(userId(user))));
    }

    /**
     * A new session with this chat's history, on the stored agent the chat was taken from as that agent
     * is now: what the hint over a chat whose agent changed offers.
     */
    @PostMapping("/sessions/{sessionId}/start-on-current-agent")
    public ResponseEntity<UiPage> startOnCurrentAgent(@PathVariable("sessionId") String sessionIdValue,
                                                      @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty() || boundAgentId(sessionOpt.get()) == null) return ResponseEntity.notFound().build();
        var forked = sessionManagement.useAgent(sessionManagement.fork(sessionId).id(), boundAgentId(sessionOpt.get()));
        log.info("Chat {} continued as {} on the current agent", sessionId, forked.id());
        return ResponseEntity.ok(shell(forked, historyOf(UserId.of(userId(user)), forked)));
    }

    private ManagedAgent effective(ManagedSession chat) {
        return ChatAgent.effective(sessionManagement, agentManagement, chat);
    }

    /** The chat's copy of its agent changes to this definition; the stored agent stays as it is. */
    private void change(ManagedSession chat, ManagedAgent effective,
                        ai.mindconnect.agent.loop.domain.AgentDefinition changed) {
        sessionManagement.changeAgent(chat.id(), effective.id() == null ? changed
                : ChatAgent.identified(effective.withDefinition(changed)).definition());
    }

    private static String orKeep(String submitted, String current) {
        return submitted == null || submitted.isBlank() ? current : submitted;
    }

    /** Opened at the chat's working directory. */
    @GetMapping("/sessions/{sessionId}/dirs-dialog")
    public ResponseEntity<UiPatch> dirDialog(@PathVariable SessionId sessionId,
                                             @CurrentUser UserId user) {
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var session = sessionOpt.get();
        return ResponseEntity.ok(openDialog("Working directory",
                session.directories().workingDirectory().map(String::valueOf).orElse("The server's default directory"),
                pickerForm(session, session.directories().workingDirectory().map(String::valueOf).orElse(null))));
    }

    /** At the root when {@code path} is none or cannot be listed: a vanished directory must not take the dialog down. */
    private ai.mindconnect.ui.model.UiForm pickerForm(ManagedSession session, String path) {
        ai.mindconnect.agent.management.directory.WorkingDirBrowser.Listing listing;
        try {
            listing = dirBrowser.list(session.userId().value(), path);
        } catch (RuntimeException e) {
            listing = dirBrowser.list(session.userId().value(), null);
        }
        return ai.mindconnect.chatui.ui.component.DirectoryPickerComponent.form(SessionOwnership.idOf(session), session, listing);
    }

    @GetMapping("/sessions/{sessionId}/dirs")
    public ResponseEntity<UiPatch> browseDirs(@PathVariable SessionId sessionId,
                                              @RequestParam(required = false) String path,
                                              @CurrentUser UserId user) {
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var listing = dirBrowser.list(sessionOpt.get().userId().value(), path);
        return ResponseEntity.ok(redrawnPicker(sessionOpt.get(), listing));
    }

    @PostMapping("/sessions/{sessionId}/dirs/go")
    public ResponseEntity<UiPatch> goDir(@PathVariable SessionId sessionId,
                                         @RequestBody Map<String, Object> raw,
                                         @CurrentUser UserId user) {
        return browseDirs(sessionId, pathOf(raw), user);
    }

    /** The composer redraws, since its directory button names the folder. */
    @PostMapping("/sessions/{sessionId}/dirs/use")
    public ResponseEntity<UiPatch> useDir(@PathVariable SessionId sessionId,
                                          @RequestBody Map<String, Object> raw,
                                          @CurrentUser UserId user) {
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        sessionManagement.changeDirectories(sessionId,
                sessionOpt.get().directories().withWorkingDirectory(Optional.ofNullable(pathOf(raw)).map(Path::of)));
        var saved = sessionManagement.getSession(sessionId);
        return ResponseEntity.ok(UiPatch.of()
                .patch(UiPatch.Operation.remove("chat-dialog"))
                .patch(composerRefresh(saved))
                .toast(ai.mindconnect.ui.model.UiToast.success(saved.directories().workingDirectory().isPresent()
                        ? "Working directory: " + saved.directories().workingDirectory().get()
                        : "Working in the server's default directory.").title("Working directory")));
    }

    @PostMapping("/sessions/{sessionId}/dirs/create")
    public ResponseEntity<UiPatch> createDir(@PathVariable SessionId sessionId,
                                             @RequestBody Map<String, Object> raw,
                                             @CurrentUser UserId user) {
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var session = sessionOpt.get();
        String name = raw == null ? null
                : new FormBody(raw).str(ai.mindconnect.chatui.ui.component.DirectoryPickerComponent.NEW_FOLDER_FIELD);
        var created = dirBrowser.create(session.userId().value(), pathOf(raw), name);
        return ResponseEntity.ok(redrawnPicker(session, dirBrowser.list(session.userId().value(), created.toString()))
                .toast(ai.mindconnect.ui.model.UiToast.success("Created " + created).title("New folder")));
    }

    @PostMapping("/sessions/{sessionId}/dirs/add")
    public ResponseEntity<UiPatch> addDir(@PathVariable SessionId sessionId,
                                          @RequestBody Map<String, Object> raw,
                                          @CurrentUser UserId user) {
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        String path = pathOf(raw);
        if (path == null) throw new IllegalArgumentException("Type or pick a directory to add first");
        var session = sessionOpt.get();
        sessionManagement.changeDirectories(sessionId, session.directories().withAdditionalDirectories(
                java.util.stream.Stream.concat(session.directories().additionalDirectories().stream(), java.util.stream.Stream.of(Path.of(path)))
                        .toList()));
        var saved = sessionManagement.getSession(sessionId);
        return ResponseEntity.ok(redrawnPicker(saved, dirBrowser.list(saved.userId().value(), path))
                .toast(ai.mindconnect.ui.model.UiToast.success("Added " + path).title("Additional directories")));
    }

    @PostMapping("/sessions/{sessionId}/dirs/remove")
    public ResponseEntity<UiPatch> removeDir(@PathVariable SessionId sessionId,
                                             @RequestParam String path,
                                             @CurrentUser UserId user) {
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var session = sessionOpt.get();
        sessionManagement.changeDirectories(sessionId, session.directories().withAdditionalDirectories(
                session.directories().additionalDirectories().stream().filter(d -> !d.toString().equals(path)).toList()));
        var saved = sessionManagement.getSession(sessionId);
        return ResponseEntity.ok(redrawnPicker(saved, dirBrowser.list(saved.userId().value(),
                        saved.directories().workingDirectory().map(String::valueOf).orElse(null)))
                .toast(ai.mindconnect.ui.model.UiToast.success("Removed " + path).title("Additional directories")));
    }

    /** The card helpers know a sub-agent's run by a UUID; its session's id gives one. */
    private static java.util.UUID taskOf(SessionId subSession) {
        return java.util.UUID.nameUUIDFromBytes(
                subSession.value().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private UiPatch redrawnPicker(ManagedSession session,
                                  ai.mindconnect.agent.management.directory.WorkingDirBrowser.Listing listing) {
        return UiPatch.of().patch(UiPatch.Operation.replace(
                ai.mindconnect.chatui.ui.component.DirectoryPickerComponent.ID,
                ai.mindconnect.chatui.ui.component.DirectoryPickerComponent.form(SessionOwnership.idOf(session), session, listing)));
    }

    /** {@code null} when empty. */
    private static String pathOf(Map<String, Object> raw) {
        String path = raw == null ? null
                : new FormBody(raw).str(ai.mindconnect.chatui.ui.component.DirectoryPickerComponent.PATH_FIELD);
        return path == null || path.isBlank() ? null : path.trim();
    }

    /**
     * Rebuilt whole rather than patched in pieces, so directory, file and tool
     * counts never disagree. Keeps the composer's state: a tool switched on
     * mid-turn must not swap Stop for Send.
     */
    private UiPatch.Operation composerRefresh(ManagedSession session) {
        var agent = effective(session);
        boolean streaming = activeStreams.findHandle(
                ai.mindconnect.chatui.service.SessionOwnership.channelOf(SessionOwnership.idOf(session))).isPresent();
        var form = new ai.mindconnect.chatui.ui.component.ChatFormComponent(
                        SessionOwnership.idOf(session), ChatAgent.id(agent), streaming)
                .withModelLabel(ai.mindconnect.chatui.ui.component.ModelLabel.of(
                        llmConfigService, environment, ChatAgent.model(agent)))
                .withAttachments(sessionFileService.attachments(SessionOwnership.idOf(session)))
                .withAgentCounts(agent, offeredToolNames())
                .withWorkingDir(session.directories().workingDirectory().map(String::valueOf).orElse(null))
                .withDirChoice(workingDirPolicy.allowsChoice())
                .withVoice(voicePath);
        return UiPatch.Operation.replace(form.id(), form.render());
    }

    @GetMapping("/sessions/{sessionId}/rename")
    public ResponseEntity<UiPatch> renameDialog(@PathVariable("sessionId") String sessionIdValue,
                                                @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        String current = sessionOpt.get().title().orElse(null);

        var form = ai.mindconnect.ui.model.UiForm.of("chat-rename-" + sessionId.value(), "Rename chat")
                .field(ai.mindconnect.ui.model.UiField.text("title", "Title", current)
                        .asEditable().asRequired())
                .action(UiAction.primary("save", "Save").icon("save")
                        .onClick(trigger(on(ChatUiController.class).rename(sessionId.value(), null, null),
                                "chat-rename-" + sessionId.value())))
                .action(UiAction.secondary("cancel", "Cancel")
                        .onClick(trigger(on(ChatUiController.class).closeDialog())));

        return ResponseEntity.ok(openDialog("Rename chat", form));
    }

    /** Redraws the whole shell: the sidebar entry changes with it. */
    @PostMapping("/sessions/{sessionId}/rename")
    public ResponseEntity<UiPage> rename(@PathVariable("sessionId") String sessionIdValue,
                                         @RequestBody Map<String, Object> raw,
                                         @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        String title = new FormBody(raw).str("title");
        if (title != null && !title.isBlank()) {
            sessionManagement.rename(sessionId, title.trim());
        }
        String userId = userId(user);
        var sessions = chats(userId);
        var current = sessionManagement.getSession(sessionId);
        return ResponseEntity.ok(shell(current, sessions));
    }

    /** Opens the newest remaining chat, or a fresh one when that was the last. */
    @PostMapping("/sessions/{sessionId}/delete")
    public ResponseEntity<UiPage> deleteSession(@PathVariable("sessionId") String sessionIdValue,
                                                @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        String userId = userId(user);
        if (ownedSession(sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        sessionManagement.delete(sessionId);
        log.info("Chat {} deleted", sessionId);

        var sessions = chats(userId);
        var newest = sessions.isEmpty()
                ? java.util.Optional.<ManagedSession>empty()
                : java.util.Optional.of(sessions.get(0));
        if (newest.isEmpty()) {
            var fresh = openDefaultChat(userId);
            return ResponseEntity.ok(shell(fresh, chats(userId)));
        }
        return ResponseEntity.ok(shell(newest.get(), sessions));
    }

    /**
     * Every endpoint that addresses a session by id goes through here, the running turn's too: an id is not
     * a secret. The session, if the caller may chat in it ({@link SessionOwnership#owned}).
     */
    java.util.Optional<ManagedSession> ownedSession(SessionId sessionId, UserId user) {
        return ownership.owned(sessionId, user);
    }

    /** Closes the open chat dialog without touching anything. */
    @PostMapping("/close-dialog")
    public ResponseEntity<UiPatch> closeDialog() {
        return ResponseEntity.ok(UiPatch.of().patch(UiPatch.Operation.remove("chat-dialog")));
    }

    static final String LAST_SHOWN_CHAT = "mc.chat.lastShown";

    /**
     * {@code null} when none. Kept in the HTTP session rather than on the
     * chat: it is where this browser was, not something about the conversation.
     */
    private static SessionId lastShownChat() {
        var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        Object value = attributes == null ? null : attributes.getAttribute(LAST_SHOWN_CHAT,
                org.springframework.web.context.request.RequestAttributes.SCOPE_SESSION);
        return value instanceof String id ? SessionId.of(id) : null;
    }

    static final String SEEN_CHATS = "mc.chat.seen";

    /**
     * Notes the chat about to be shown, so coming back lands on it again and
     * it no longer counts as new.
     */
    private static SeenChats rememberShown(SessionId sessionId) {
        var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attributes == null) return SeenChats.from(java.time.Instant.now()).withShown(sessionId);
        int session = org.springframework.web.context.request.RequestAttributes.SCOPE_SESSION;
        attributes.setAttribute(LAST_SHOWN_CHAT, sessionId.value(), session);
        Object stored = attributes.getAttribute(SEEN_CHATS, session);
        SeenChats seen = (stored instanceof SeenChats known ? known : SeenChats.from(java.time.Instant.now()))
                .withShown(sessionId);
        attributes.setAttribute(SEEN_CHATS, seen, session);
        return seen;
    }

    /** Newest first. */
    private List<ManagedSession> chats(String userId) {
        return sessionManagement.getSessions(UserId.of(userId)).stream()
                .filter(session -> ManagedSession.CHAT.equals(session.type()))
                .toList();
    }

    private UiPage shell(ManagedSession session,
                         List<ManagedSession> sessions) {
        return shell(session, sessions, ai.mindconnect.chatui.ui.component.ChatShellComponent.History.CHAT);
    }

    private UiPage shell(ManagedSession session,
                         List<ManagedSession> sessions,
                         ai.mindconnect.chatui.ui.component.ChatShellComponent.History history) {
        var seen = rememberShown(SessionOwnership.idOf(session));
        var agent = effective(session);
        SessionId chatId = SessionOwnership.idOf(session);
        // Where pages listen, the watch brings them to the list this page is rendered with.
        List<Interruption> open = sessionStreams.watch(SessionOwnership.channelOf(chatId))
                .map(TurnWatch::drawOpen).orElseGet(() -> sessionTurns.open(chatId));
        var chat = buildChatPage(session, agent);
        var connectionBadge = connectionChips.badge(session.userId(), agent.definition().tools().stream()
                .map(ai.mindconnect.agent.loop.domain.ToolBinding::toolName).toList()).orElse(null);
        var branches = ChatForks.around(sessionManagement, session);
        List<ManagedSession> listed = new ArrayList<>(sessions);
        branches.values().forEach(listed::addAll);
        var appShell = new ai.mindconnect.chatui.ui.component.ChatShellComponent(
                sessions, session, agent.definition().name(),
                chat.renderContent(InterruptionListComponent.render(chatId, interruptionCards(chatId, open)),
                        ai.mindconnect.chatui.ui.component.WaitingMessagesComponent.render(chatId,
                                sessionTurns.getWaitingMessages(chatId)),
                        connectionBadge), agentIcons())
                .withBranches(branches)
                .withActivity(runningSessions(listed))
                .withUnseen(seen.unseen(sessions))
                .withHistory(history)
                .render();
        var page = UiPage.of("/chat/sessions/" + SessionOwnership.idOf(session).value(), appShell);
        // A reload during a live turn reattaches instead of showing a dead form.
        if (!chat.activeStreams().isEmpty()) {
            page.setActiveStreams(chat.activeStreams());
        }
        return page;
    }

    /** A refused dialog value comes back as an error toast over the open dialog, not as a bare "HTTP 400". */
    @org.springframework.web.bind.annotation.ExceptionHandler({IllegalArgumentException.class, TurnRefusedException.class})
    public ResponseEntity<UiPatch> rejected(RuntimeException e) {
        return ResponseEntity.ok(UiPatch.of().toast(
                ai.mindconnect.ui.model.UiToast.error(e.getMessage() == null ? "Invalid value" : e.getMessage())
                        .title("Not applied")));
    }

    /**
     * Opens a chat on the seeded {@code default-chat} agent, so the defaults
     * everyone lands in are editable configuration, or on the built-in
     * fallback agent where none is installed.
     */
    private ManagedSession openDefaultChat(String userId) {
        return agentManagement.findAgentByName(ManagedAgent.DEFAULT_CHAT_AGENT)
                .map(agent -> chatOpener.open(ChatAgent.id(agent), UserId.of(userId), null, null, List.of()))
                .orElseGet(() -> sessionManagement.createSession(SessionSpec.of(UserId.of(userId), fallbackChatAgent())));
    }

    /** What a chat can do before anyone switches anything on. */
    private static final List<String> DEFAULT_TOOLS = List.of("todo_read", "todo_write");

    private static final int FALLBACK_MAX_ROUNDS = 10;

    /**
     * The standard model, the standard tools, nobody to delegate to.
     *
     * @throws DomainException where there is no LLM config to chat with
     */
    private ai.mindconnect.agent.loop.domain.AgentDefinition fallbackChatAgent() {
        var known = allToolNames();
        String model = defaultLlmConfigName();
        if (model == null) {
            throw DomainException.invalid("There is no LLM config to chat with");
        }
        return ai.mindconnect.agent.loop.domain.AgentDefinition.of("Chat", model)
                .withInstructions(CHAT_SYSTEM_PROMPT)
                .withToolBindings(DEFAULT_TOOLS.stream().filter(known::contains)
                        .map(name -> ToolBindingId.entry(name))
                        .toList())
                .withMaxRounds(FALLBACK_MAX_ROUNDS)
                // Its own id, as every agent has one: the tools read whose agent calls them.
                .withMetadata(AgentDefinition.AGENT_ID, java.util.UUID.randomUUID().toString())
                .withSubAgents(List.of());
    }

    private static final String CHAT_SYSTEM_PROMPT = """
            You are a helpful assistant. Be concise and practical.

            Today's date: {{ current_date }}

            Use `todo_write` to publish a plan before starting anything with
            several steps.
            """;

    /**
     * Reuses the agent's own binding for every name it already has: bare names
     * would drop what a binding carries beyond the name (approval, mount dir).
     */
    private List<ToolBinding> pickTools(ManagedAgent def, java.util.Map<String, Boolean> chosen) {
        var byName = def.definition().tools().stream().collect(java.util.stream.Collectors.toMap(
                ToolBinding::name, t -> t, (a, b) -> a));
        var known = allToolNames();
        var picked = new java.util.LinkedHashMap<String, ToolBinding>();
        // A binding the registry cannot show here stays: it was never asked about.
        for (var t : def.definition().tools()) {
            if (!known.contains(t.name())) {
                picked.put(t.name(), t);
            }
        }
        chosen.forEach((n, deferred) -> {
            if (!known.contains(n)) {
                return;
            }
            var bound = byName.get(n);
            if (bound == null) {
                bound = ToolBindingId.entry(n);
            }
            picked.put(n, bound.deferred() == deferred ? bound : new ToolBinding(bound.name(), deferred, bound.metadata()));
        });
        return List.copyOf(picked.values());
    }

    /** Name &rarr; deferred, in order. */
    private static java.util.LinkedHashMap<String, Boolean> selection(ManagedAgent def) {
        var out = new java.util.LinkedHashMap<String, Boolean>();
        def.definition().tools().forEach(t -> out.putIfAbsent(t.name(), t.deferred()));
        return out;
    }
    /** The stored agent the chat was taken from; {@code null} for none, and for one that is gone. */
    private static AgentId boundAgentId(ManagedSession session) {
        boolean deleted = session.agent().flatMap(SessionAgent::outdated)
                .filter(SessionAgent.Outdated.AGENT_DELETED::equals).isPresent();
        return deleted ? null : session.agentId().orElse(null);
    }

    /** Read in one go rather than one lookup per conversation. */
    private java.util.Map<AgentId, String> agentIcons() {
        var icons = new java.util.HashMap<AgentId, String>();
        for (ManagedAgent a : agentManagement.getAgents()) {
            icons.put(ChatAgent.id(a), ChatAgent.icon(a));
        }
        return icons;
    }

    /**
     * The ones filed under {@code assistants}: a sub-agent expects a
     * self-contained brief, and a utility answers in one fixed shape. The
     * current agent stays, so Apply does not silently reassign the chat.
     */
    private List<ManagedAgent> selectableAgents(AgentId currentAgentId) {
        return agentManagement.getAgents().stream()
                .filter(a -> a.status() != ManagedAgent.Status.DEPRECATED)
                .filter(a -> CHAT_GROUP.equals(ChatAgent.group(a)) || ChatAgent.id(a).equals(currentAgentId))
                .toList();
    }

    private static final String CHAT_GROUP = "assistants";

    private List<String> allToolNames() {
        var names = new java.util.TreeSet<String>();
        toolRegistry.toolNamesByGroup().values().forEach(names::addAll);
        return List.copyOf(names);
    }

    /**
     * The models the settings offer: the ones the user may use, and the one the chat runs on now — a stored
     * agent's own model is the user's with the agent, and Apply must not change what the form did not.
     */
    private List<ai.mindconnect.llm.management.domain.LlmConfig> pickableConfigs(String current) {
        return llmConfigService.getConfigs().stream()
                .filter(config -> config.name().equals(current) || usable(config.name()))
                .toList();
    }

    /** Whether the scope's user may pick the model {@code name}: what the access guard says, all where there is none. */
    private boolean usable(String name) {
        return registry.find(ai.mindconnect.agent.access.port.in.AccessGuard.class)
                .map(guard -> guard.allows(ai.mindconnect.agent.access.domain.AccessAction.USE,
                        ai.mindconnect.agent.access.domain.AccessResource.LlmConfig.of(name)))
                .orElse(true);
    }

    /**
     * {@code agent-default}, a swappable pointer at the default, else the first configured model — of the
     * ones the user may use.
     */
    private String defaultLlmConfigName() {
        var names = llmConfigService.getConfigs().stream()
                .map(ai.mindconnect.llm.management.domain.LlmConfig::name)
                .filter(this::usable)
                .toList();
        return names.stream().filter("agent-default"::equals).findFirst()
                .or(() -> names.stream().findFirst())
                .orElse(null);
    }

    private static String userId(UserId user) {
        return user.value();
    }

    @PostMapping("/agents/{agentId}/sessions")
    public ResponseEntity<UiPage> startSession(@PathVariable("agentId") String agentIdValue,
                                               @CurrentUser UserId user) {
        return startSession(agentIdValue, user, ManagedSession.CHAT);
    }

    /**
     * For a feature that hosts its own conversations in the chat's page. A type
     * other than {@link ManagedSession#CHAT} keeps the session out of the
     * chat's history.
     */
    public ResponseEntity<UiPage> startSession(String agentIdValue, UserId user, String type) {
        return startSession(agentIdValue, user, type,
                ai.mindconnect.chatui.ui.component.ChatShellComponent.History.CHAT);
    }

    /** With the history drawer on the feature's own URLs, so it never leaves the feature. */
    public ResponseEntity<UiPage> startSession(String agentIdValue, UserId user, String type,
                                               ai.mindconnect.chatui.ui.component.ChatShellComponent.History history) {
        AgentId agentId = AgentId.of(agentIdValue);
        String userId = user.value();
        return agentManagement.findAgentById(agentId)
                .map(agent -> {
                    var session = chatOpener.open(agentId, UserId.of(userId), type, null, List.of());
                    return ResponseEntity.ok(shell(session, historyOf(UserId.of(userId), session), history));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /** For a session of another type: the user's conversations of that type with the same agent. */
    private List<ManagedSession> historyOf(UserId userId, ManagedSession session) {
        if (ManagedSession.CHAT.equals(session.type())) {
            return chats(userId.value());
        }
        String agentId = session.agentId().map(id -> id.value()).orElse(null);
        return sessionManagement.getSessions(userId).stream()
                .filter(listed -> session.type().equals(listed.type())
                        && java.util.Objects.equals(listed.agentId().map(id -> id.value()).orElse(null), agentId))
                .toList();
    }

    /** {@code kind=images} narrows the attach dialog to pictures. */
    public static final String ATTACH_IMAGES = "images";
    /** {@code kind=files}: every file kind. */
    public static final String ATTACH_FILES = "files";

    /**
     * What is already attached plus the drop zone; uploads patch the list in
     * place, so it stays current while files arrive.
     */
    @GetMapping("/sessions/{sessionId}/attach-dialog")
    public ResponseEntity<UiPatch> attachDialog(@PathVariable("sessionId") String sessionIdValue,
                                                @RequestParam(defaultValue = ATTACH_FILES) String kind,
                                                @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (ownedSession(sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        boolean imagesOnly = ATTACH_IMAGES.equals(kind);
        // Each dialog lists only its own kind: two panels over one set of files.
        var listed = imagesOnly
                ? ai.mindconnect.chatui.ui.component.ChatAttachmentsComponent.Kind.IMAGES
                : ai.mindconnect.chatui.ui.component.ChatAttachmentsComponent.Kind.DOCUMENTS;
        var body = ai.mindconnect.ui.model.UiStack.of("chat-attach-body");
        body.gap(12);
        body.child(ai.mindconnect.chatui.ui.component.ChatAttachmentsComponent
                .node(sessionId, listed, sessionFileService.attachments(sessionId), sessionFileService.listAttachments(sessionId)));
        body.child(ai.mindconnect.chatui.ui.component.ChatAttachmentsComponent.attachZone(sessionId, imagesOnly));
        return ResponseEntity.ok(openDialog(imagesOnly ? "Add images" : "Attached files", body));
    }

    /**
     * The chat's agent is a template: the pickers offer everything there is,
     * start from what the agent brought, and write the chat's own choice once
     * something is switched.
     */
    @GetMapping("/sessions/{sessionId}/tools-dialog")
    public ResponseEntity<UiPatch> toolsDialog(@PathVariable("sessionId") String sessionIdValue,
                                               @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(openDialog("Tools", toolsPicker(sessionOpt.get())));
    }

    private ai.mindconnect.ui.model.UiNode toolsPicker(ManagedSession session) {
        var effective = effective(session);
        var byGroup = offeredToolsByGroup();
        String sessionId = SessionOwnership.idOf(session).value();
        return ToolPickerComponent.node(byGroup, ToolPickerComponent.states(effective),
                ToolPickerComponent.subgroups(toolRegistry, byGroup),
                (tool, state) -> trigger(on(ChatUiController.class).setTool(sessionId, tool, state, null)),
                (group, state) -> trigger(on(ChatUiController.class).setToolGroup(sessionId, group, state, null)),
                connectionChips.forPicker(session.userId(), byGroup));
    }

    private java.util.Set<String> offeredToolNames() {
        return ToolPickerComponent.offered(offeredToolsByGroup());
    }

    private java.util.TreeMap<String, java.util.Set<String>> offeredToolsByGroup() {
        return ToolPickerComponent.offeredByGroup(toolRegistry, PluginTool.offeredNames(registry));
    }

    @PostMapping("/sessions/{sessionId}/tools")
    public ResponseEntity<UiPatch> setTool(@PathVariable("sessionId") String sessionIdValue,
                                           @RequestParam String tool,
                                           @RequestParam ToolState state,
                                           @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var effective = effective(sessionOpt.get());
        var chosen = selection(effective);
        apply(chosen, tool, state);
        var saved = replaceTools(sessionOpt.get(), chosen, null);
        return ResponseEntity.ok(afterToolChange(saved,
                ToolPickerComponent.BODY_ID,
                toolsPicker(saved)));
    }

    /** Sets the tools the group holds now; one that joins later is not switched by this. */
    @PostMapping("/sessions/{sessionId}/tools/group")
    public ResponseEntity<UiPatch> setToolGroup(@PathVariable("sessionId") String sessionIdValue,
                                                @RequestParam String group,
                                                @RequestParam ToolState state,
                                                @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var effective = effective(sessionOpt.get());
        var chosen = selection(effective);
        offeredToolsByGroup().getOrDefault(group, java.util.Set.of())
                .forEach(tool -> apply(chosen, tool, state));
        var saved = replaceTools(sessionOpt.get(), chosen, null);
        return ResponseEntity.ok(afterToolChange(saved,
                ToolPickerComponent.BODY_ID,
                toolsPicker(saved)));
    }

    private static void apply(java.util.Map<String, Boolean> chosen, String tool, ToolState state) {
        switch (state) {
            case OFF -> chosen.remove(tool);
            case ON -> chosen.put(tool, false);
            case SEARCH -> chosen.put(tool, true);
        }
    }

    @GetMapping("/sessions/{sessionId}/subagents-dialog")
    public ResponseEntity<UiPatch> subAgentsDialog(@PathVariable("sessionId") String sessionIdValue,
                                                   @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(openDialog("Sub-agents", subAgentsPicker(sessionOpt.get())));
    }

    private ai.mindconnect.ui.model.UiNode subAgentsPicker(ManagedSession session) {
        var effective = effective(session);
        return ai.mindconnect.chatui.ui.component.ChatSubAgentsComponent.node(
                SessionOwnership.idOf(session), delegatableAgents(effective),
                java.util.Set.copyOf(ChatAgent.subAgents(effective)));
    }

    /** The delegation tools come and go with the sub-agents in the runtime: nothing else to write. */
    @PostMapping("/sessions/{sessionId}/subagents")
    public ResponseEntity<UiPatch> setSubAgent(@PathVariable("sessionId") String sessionIdValue,
                                               @RequestParam String agent,
                                               @RequestParam boolean on,
                                               @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var effective = effective(sessionOpt.get());
        var subAgents = new java.util.LinkedHashSet<>(ChatAgent.subAgents(effective));
        if (on) {
            subAgents.add(agent);
        } else {
            subAgents.removeIf(agent::equalsIgnoreCase);
        }
        var saved = replaceTools(sessionOpt.get(), selection(effective), List.copyOf(subAgents));
        return ResponseEntity.ok(afterToolChange(saved,
                ai.mindconnect.chatui.ui.component.ChatSubAgentsComponent.BODY_ID,
                subAgentsPicker(saved)));
    }

    /** Every callable agent except the chat's own and the deprecated ones. */
    private List<ManagedAgent> delegatableAgents(ManagedAgent effective) {
        return agentManagement.getAgents().stream()
                .filter(a -> a.status() != ManagedAgent.Status.DEPRECATED)
                .filter(a -> AgentMetadata.callable(a.definition()))
                .filter(a -> !a.id().equals(effective.id()))
                .toList();
    }

    private static final java.time.Duration SUBAGENT_TEST_TIMEOUT = java.time.Duration.ofMinutes(3);

    @GetMapping("/sessions/{sessionId}/subagents/test-dialog")
    public ResponseEntity<UiPatch> subAgentTestDialog(@PathVariable("sessionId") String sessionIdValue,
                                                      @RequestParam String agent,
                                                      @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var def = agentManagement.findAgentByName(agent);
        if (def.isEmpty()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(openDialog("Test " + def.get().definition().name(),
                ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.node(
                        sessionId, def.get(), null, null)));
    }

    /**
     * The agent runs in a child session of this chat, as a sub-agent does, so
     * it works in the chat's directories and stays out of the chat history;
     * the session is deleted once the turn stands still. What a tool asks is
     * not answered here: the test ends with the question, which the dialog shows.
     */
    @PostMapping("/sessions/{sessionId}/subagents/test")
    public ResponseEntity<UiPatch> testSubAgent(@PathVariable("sessionId") String sessionIdValue,
                                                @RequestParam String agent,
                                                @RequestBody(required = false) Map<String, Object> raw,
                                                @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var defOpt = agentManagement.findAgentByName(agent);
        if (defOpt.isEmpty()) return ResponseEntity.notFound().build();
        var def = defOpt.get();
        String message = raw == null ? null : new FormBody(raw).str("message");
        ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result result;
        if (message == null || message.isBlank()) {
            result = ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result.failed(
                    "Type a message first.", 0);
        } else {
            result = runSubAgentTest(sessionOpt.get(), def, message.strip());
        }
        return ResponseEntity.ok(UiPatch.of().patch(UiPatch.Operation.replace(
                ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.BODY_ID,
                ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.node(
                        sessionId, def, message, result))));
    }

    private ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result runSubAgentTest(
            ManagedSession chat, ManagedAgent def, String message) {
        long start = System.currentTimeMillis();
        ManagedSession test = null;
        try {
            SessionSpec spec = def.sessionSpec(chat.userId()).childOf(chat.id())
                    .withDirectories(chat.directories());
            test = sessionManagement.createSession(spec);
            // Spares the title generator a call for a session that is gone in a minute.
            sessionManagement.rename(test.id(), "Test: " + def.definition().name());
            TurnId turn = sessionTurns.submit(SessionOwnership.idOf(test),
                    List.of(new ai.mindconnect.agent.loop.domain.ContentPart.Text(message)), TurnListener.NOBODY);
            Turn stood = registry.get(ai.mindconnect.agent.session.port.in.TurnService.class)
                    .awaitStandstill(turn, SUBAGENT_TEST_TIMEOUT);
            if (!stood.standsStill()) {
                sessionTurns.cancel(test.id());
                return ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result.failed(
                        "No answer within " + SUBAGENT_TEST_TIMEOUT.toMinutes() + " minutes.",
                        System.currentTimeMillis() - start);
            }
            if (stood.waitsForAnswer()) {
                return ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result.asked(
                        stood.interruptions(), System.currentTimeMillis() - start);
            }
            return ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result.answered(
                    stood.answered().text(), System.currentTimeMillis() - start);
        } catch (RuntimeException e) {
            // A wait that is interrupted fails and leaves the thread interrupted.
            if (Thread.currentThread().isInterrupted()) {
                if (test != null) sessionTurns.cancel(test.id());
                return ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result.failed(
                        "Interrupted", System.currentTimeMillis() - start);
            }
            log.warn("Sub-agent test of '{}' failed: {}", def.definition().name(), e.getMessage());
            return ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result.failed(
                    e.getMessage(), System.currentTimeMillis() - start);
        } finally {
            if (test != null) {
                deleteWithSubSessions(SessionOwnership.idOf(test));
            }
        }
    }

    /** Deepest first; best effort. */
    private void deleteWithSubSessions(SessionId sessionId) {
        for (ManagedSession child : sessionManagement.getChildSessions(sessionId)) {
            deleteWithSubSessions(SessionOwnership.idOf(child));
        }
        try {
            sessionManagement.delete(sessionId);
        } catch (RuntimeException e) {
            log.warn("Could not delete test session {}: {}", sessionId, e.getMessage());
        }
    }

    /** The composer is redrawn too: its "+" carries the tool count. */
    private UiPatch afterToolChange(ManagedSession saved, String bodyId,
                                    ai.mindconnect.ui.model.UiNode body) {
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(bodyId, body))
                .patch(composerRefresh(saved));
    }

    /**
     * Everything else the chat chose is carried over untouched, unlike the
     * settings handler, which also decides who the chat's agent is.
     *
     * @param chosen tool name &rarr; deferred, the tools the chat carries
     * @param subAgents the agents this chat may call, an empty list nobody; {@code null} keeps them as they are
     */
    private ManagedSession replaceTools(ManagedSession session, java.util.Map<String, Boolean> chosen,
                                      List<String> subAgents) {
        var effective = effective(session);
        var changed = ChatAgent.withTools(effective.definition(), pickTools(effective, chosen));
        if (subAgents != null) {
            changed = changed.withSubAgents(subAgents);
        }
        if (!changed.equals(effective.definition())) {
            change(session, effective, changed);
        }
        return sessionManagement.getSession(session.id());
    }

    /** One dialog id, so a second picker replaces the first instead of stacking modals. */
    private static UiPatch openDialog(String title, ai.mindconnect.ui.model.UiNode body) {
        return openDialog(title, null, body);
    }

    /** @param closeHref where closing the dialog navigates in SSR mode; null stays put */
    private static UiPatch openDialog(String title, String closeHref,
                                      ai.mindconnect.ui.model.UiNode body) {
        var dlg = ai.mindconnect.ui.model.UiDialog.of(title, closeHref, body);
        dlg.setId("chat-dialog");
        return UiPatch.of()
                .patch(UiPatch.Operation.remove("chat-dialog"))
                .patch(UiPatch.Operation.append("sui-dialogs", dlg));
    }

    @GetMapping("/sessions/{sessionId}")
    public ResponseEntity<UiPage> getSession(@PathVariable("sessionId") String sessionIdValue,
                                             @CurrentUser UserId user) {
        return getSession(sessionIdValue, user, ai.mindconnect.chatui.ui.component.ChatShellComponent.History.CHAT);
    }

    /** For a feature that hosts conversations of its own type in this page. */
    public ResponseEntity<UiPage> getSession(String sessionIdValue, UserId user,
                                             ai.mindconnect.chatui.ui.component.ChatShellComponent.History history) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        return ownedSession(sessionId, user)
                .map(session -> ResponseEntity.ok(shell(session,
                        historyOf(UserId.of(userId(user)), session), history)))
                .orElse(ResponseEntity.notFound().build());
    }

    /** The chat page for the session as it is stored now. */
    private ChatPage buildChatPage(ManagedSession session,
                                   ManagedAgent agent) {
        var history = sessionManagement.getMessages(session.id());
        var memory  = safeMemorySnapshot(SessionOwnership.idOf(session));
        // The registry decides whether a turn streams, so a page rendered mid-turn shows Stop.
        String channelId = ai.mindconnect.chatui.service.SessionOwnership.channelOf(SessionOwnership.idOf(session));
        var handleOpt = activeStreams.findHandle(channelId);
        var page = new ChatPage(session, agent, history, memory, handleOpt.isPresent(),
                callReader(SessionOwnership.idOf(session),
                        handleOpt.map(ai.mindconnect.chatui.service.ActiveStreams.Handle::turn).orElse(null)),
                objectMapper)
                .withModelLabel(ai.mindconnect.chatui.ui.component.ModelLabel.of(
                        llmConfigService, environment, ChatAgent.model(agent)))
                .withHostLinks(hostLinks)
                .withOfferedTools(offeredToolNames());
        page.withAttachments(sessionFileService.attachments(SessionOwnership.idOf(session)));
        page.withDirChoice(workingDirPolicy.allowsChoice());
        page.withVoice(voicePath);
        // Every render hands the client this session's stream, running turn or
        // not: a client with nothing to listen to cannot learn that a turn began.
        // The cursor is the current position: the page already shows what was
        // published, and the patches are APPENDs.
        long from = sessionStreams.find(channelId)
                .map(ai.mindconnect.chatui.service.StreamBus::lastSeq).orElse(0L);
        String agentLabel = agent.definition().name() != null ? agent.definition().name() : "Agent";
        // What a surface linking back calls this page: the framework cannot know it is a chat.
        String returnLabel = session.title().filter(title -> !title.isBlank()).orElse(agentLabel);
        page.withActiveStreams(java.util.List.of(
                ai.mindconnect.ui.model.UiPage.ActiveStream.of(
                        channelId,
                        "/chat/api/streams/" + channelId + "/sse?from=" + from,
                        handleOpt.map(ai.mindconnect.chatui.service.ActiveStreams.Handle::label)
                                .orElse(agentLabel),
                        "/chat/sessions/" + SessionOwnership.idOf(session).value(),
                        returnLabel)));
        return page;
    }

    /** The sessions with a turn in flight — the stream registry is the truth, as for the Stop button. */
    private java.util.Set<SessionId> runningSessions(List<ManagedSession> sessions) {
        java.util.Set<SessionId> running = new java.util.HashSet<>();
        for (var s : sessions) {
            SessionId id = s.id();
            if (activeStreams.findHandle(ai.mindconnect.chatui.service.SessionOwnership.channelOf(id)).isPresent()) running.add(id);
        }
        return running;
    }

    private List<UiList.Item> interruptionCards(SessionId chat, List<Interruption> open) {
        return open.stream().map(question -> interruptionCard(chat, question)).toList();
    }

    /**
     * The card of a question a call in the chat's session tree asks — the one card, for a page that
     * is rendered and for one that is open when the question is told: an approval with what the
     * tool runs with, any other question with what it asks.
     */
    private UiList.Item interruptionCard(SessionId chat, Interruption question) {
        Map<String, Object> shown = question.toolApproval().isPresent() ? question.runsWith() : question.details();
        String json;
        try {
            json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(shown);
        } catch (Exception e) {
            json = String.valueOf(shown);
        }
        return ai.mindconnect.chatui.ui.component.InterruptionCardComponent.card(chat, question, json,
                SessionViewTextFormatter.DT_FMT.format(
                        Optional.ofNullable(question.requestedAt()).orElseGet(java.time.Instant::now)),
                askingSessionName(chat, question.sessionId()));
    }

    /** The sub-agent session's name ({@code operator-1}), else its id; {@code null} when the chat's own agent asks. */
    private String askingSessionName(SessionId chat, SessionId askingSessionId) {
        if (askingSessionId == null || askingSessionId.equals(chat)) {
            return null;
        }
        return sessionService.findSession(askingSessionId)
                .flatMap(Session::subAgentSessionName)
                .orElse(askingSessionId.value());
    }

    /**
     * What the stored tool calls of a session are drawn from: the trees of the sub-agents they called,
     * and the turn whose calls without a result still run.
     *
     * @param underWay the session's turn under way; {@code null} when none is
     */
    private ai.mindconnect.chatui.ui.component.MessageListComponent.StoredCallReader callReader(
            SessionId session, TurnId underWay) {
        return new ai.mindconnect.chatui.ui.component.MessageListComponent.StoredCallReader() {
            @Override
            public List<TaskCardComponent> cardsFor(String toolCallId, String inputJson, String resultText) {
                return buildSubAgentCards(session, toolCallId, inputJson, resultText);
            }

            @Override
            public boolean underWay(TurnMessage message) {
                return underWay != null && underWay.equals(message.turnId());
            }

            @Override
            public boolean cancelled(TurnMessage message) {
                return Optional.ofNullable(message.turnId()).flatMap(registry.get(TurnService.class)::findTurn)
                        .filter(turn -> turn.status() == TurnStatus.CANCELLED).isPresent();
            }
        };
    }

    /**
     * Rebuilds the nested sub-agent card tree for one parent tool call on a
     * full page render. Several sessions share one call id in a parallel
     * {@code run_agents} batch. A card stands as the sub-agent's turn does: running until that turn
     * has ended — in the background too, where the call has its result at once —, failed when it
     * failed or was cancelled, else done.
     */
    private List<TaskCardComponent> buildSubAgentCards(SessionId parentSessionId, String toolCallId,
                                                       String inputJson, String resultText) {
        if (toolCallId == null || toolCallId.isBlank()) return List.of();
        List<ManagedSession> children;
        try {
            children = sessionManagement.getChildSessions(parentSessionId).stream()
                    .filter(s -> toolCallId.equals(s.metadata().get(Session.PARENT_TOOL_CALL_ID)))
                    .sorted(java.util.Comparator.comparing(
                            ManagedSession::createdAt))
                    .toList();
        } catch (Exception e) {
            log.warn("Failed to list sub-sessions of {} for toolCall {}: {}",
                    parentSessionId, toolCallId, e.getMessage());
            return List.of();
        }

        List<TaskCardComponent> cards = new java.util.ArrayList<>();
        for (var child : children) {
            try {
                var childAgent = sessionManagement.findAgent(child.id()).map(ManagedAgent::of).orElse(null);
                String agentName = childAgent != null ? childAgent.definition().name() : "sub-agent";
                var childHistory = sessionManagement.getMessages(child.id());
                Optional<Turn> turn = lastTurn(child.id(), childHistory);
                boolean running = turn.filter(last -> !last.status().isFinal()).isPresent();

                // A throwaway component reuses the historic-card grouping, recursing for this child.
                var childComp = new ai.mindconnect.chatui.ui.component.MessageListComponent(
                        SessionOwnership.idOf(child), childAgent, childHistory, null,
                        callReader(SessionOwnership.idOf(child), running ? turn.get().id() : null), objectMapper);

                var childList = TaskCardComponent.subAgentChildList(SessionOwnership.idOf(child).value());
                for (TaskCardComponent t : childComp.allHistoricTaskCards()) {
                    childList.item(((UiList) t.render()).getItems().get(0));
                }
                // The thought goes after the tools, ahead of the answer, as the live stream put it.
                if (!running) {
                    childComp.lastAssistantThinkingCard().ifPresent(card ->
                            childList.item(((UiList) card.render()).getItems().get(0)));
                }

                // The child's own task reads better than the shared parent args of a batch.
                String childInput = firstUserText(childHistory);
                if (childInput == null || childInput.isBlank()) childInput = inputJson;

                // While running, the live done patch appends the answer later.
                String lastText = running ? null : childComp.lastAssistantText();
                boolean answered = lastText != null && !lastText.isBlank();
                // A turn the runtime keeps no longer has ended: without an answer it counts as failed.
                boolean failed = turn.map(last -> last.status() == TurnStatus.FAILED
                        || last.status() == TurnStatus.CANCELLED).orElse(!answered);
                String answer = answered ? lastText : resultText;
                // Must match the live stream's id, so a reload mid-run keeps receiving its patches.
                String nodeId = "task-sub-" + SessionOwnership.idOf(child).value();
                cards.add(TaskCardComponent.historicSubAgent(
                        new TaskCardComponent.SubAgentCall(nodeId, agentName,
                                SessionOwnership.idOf(child).value(), childInput),
                        childList,
                        running ? null : new TaskCardComponent.ToolOutcome(answer, 0L, failed, null, false)));
            } catch (Exception e) {
                log.warn("Failed to build sub-agent card for session {}: {}",
                        SessionOwnership.idOf(child), e.getMessage());
            }
        }
        return cards;
    }

    /** The turn of a sub-agent's session that is under way, else the one that wrote last; empty once the runtime has forgotten it. */
    private Optional<Turn> lastTurn(SessionId session, List<ai.mindconnect.agent.management.domain.ManagedMessage> history) {
        TurnService turnService = registry.get(TurnService.class);
        return turnService.findUnfinishedTurn(session).or(() -> history.stream()
                .max(java.util.Comparator.comparingLong(ai.mindconnect.agent.management.domain.ManagedMessage::sequence))
                .map(last -> last.message().turnId())
                .flatMap(turnService::findTurn));
    }

    /** The task a (sub-)session was given. */
    private static String firstUserText(List<ai.mindconnect.agent.management.domain.ManagedMessage> history) {
        return history.stream()
                .filter(m -> m.message().type() == ai.mindconnect.agent.loop.domain.TurnMessage.Type.USER)
                .min(java.util.Comparator.comparingLong(ai.mindconnect.agent.management.domain.ManagedMessage::sequence))
                .map(m -> m.message().text())
                .orElse(null);
    }

    /** Cooperative: 204 once a live turn is signalled, 404 when none runs or the session is not the caller's. */
    @DeleteMapping("/sessions/{sessionId}/chat")
    public ResponseEntity<Void> cancelChat(@PathVariable("sessionId") String sessionIdValue,
                                           @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (ownedSession(sessionId, user).isEmpty()) return ResponseEntity.notFound().build();
        boolean cancelled = sessionTurns.cancel(sessionId);
        log.info("DELETE /chat/api/sessions/{}/chat → cancelled={}", sessionId.value(), cancelled);
        return cancelled ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    /**
     * Only deleting to the end is supported: {@code toSeq} must be
     * {@code Integer.MAX_VALUE}. Sub-agent sessions of the removed turns are
     * not cleaned up.
     */
    @DeleteMapping("/sessions/{sessionId}/messages")
    public ResponseEntity<UiPatch> deleteMessages(@PathVariable("sessionId") String sessionIdValue,
                                                   @RequestParam long fromSeq,
                                                   @RequestParam long toSeq,
                                                   @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        log.info("DELETE /chat/api/sessions/{}/messages fromSeq={} toSeq={}", sessionId.value(), fromSeq, toSeq);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var agentOpt = java.util.Optional.of(effective(sessionOpt.get()));
        if (agentOpt.isEmpty()) return ResponseEntity.notFound().build();

        if (toSeq != Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Messages are deleted from one on to the end of the conversation");
        }
        try {
            sessionManagement.deleteMessagesFrom(sessionId, fromSeq);
        } catch (IllegalStateException turnUnderWay) {
            return rejected(turnUnderWay);
        }

        return ResponseEntity.ok(
                buildChatPage(sessionOpt.get(), agentOpt.get()).headerOnly());
    }

    @PostMapping("/sessions/{sessionId}/chat/stream")
    public ResponseEntity<ai.mindconnect.ui.model.UiPatch> chatStream(@PathVariable("sessionId") String sessionIdValue,
                                                 @RequestBody Map<String, Object> raw,
                                                 @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var body = new FormBody(raw);
        String text = body.str("message");
        if (text == null || text.isBlank()) {
            return ResponseEntity.badRequest().build();
        }

        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        submit(sessionId, List.of(new ai.mindconnect.agent.loop.domain.ContentPart.Text(text)));
        return ResponseEntity.ok(UiPatch.of());
    }

    /**
     * Sets the turn going, on a session whose stream is open: its watch then hears the turn from its
     * beginning and draws it on the session's stream, the one every page of the chat reads.
     */
    private void submit(SessionId sessionId, List<ai.mindconnect.agent.loop.domain.ContentPart> input) {
        sessionStreams.bus(SessionOwnership.channelOf(sessionId));
        sessionTurns.submit(sessionId, input, TurnListener.NOBODY);
    }

    /**
     * The answer to any card of a question; the call id is the whole identity. A decision on an
     * approval comes as {@code approved} and {@code remember}, a reply in words as the {@code text}
     * of the card's form; a reply without words answers nothing. The turn goes on, and the
     * session's watch draws it on, as it does for an answer given anywhere else, and takes the card
     * away once the question is open no more. The response draws nothing: it may reach the page after
     * the stream has drawn what came next.
     */
    @PostMapping("/sessions/{sessionId}/interruptions/answer")
    public ResponseEntity<UiPatch> interruptionAnswered(@PathVariable("sessionId") String sessionIdValue,
                                                        @RequestParam String interruptionId,
                                                        @RequestParam(required = false) Boolean approved,
                                                        @RequestParam(required = false) Boolean remember,
                                                        @RequestBody(required = false) Map<String, Object> raw,
                                                        @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (ownedSession(sessionId, user).isEmpty()) return ResponseEntity.notFound().build();
        String text = raw == null ? null : new FormBody(raw).str("text");
        if (approved == null && (text == null || text.isBlank())) {
            return ResponseEntity.ok(UiPatch.of());
        }
        var answer = new ai.mindconnect.agentrest.dto.InterruptionAnswerJson(
                approved, remember, null, approved == null ? text : null).answerTo(interruptionId);
        boolean delivered = registry.get(TurnService.class).submitResume(sessionId, List.of(answer))
                .notDelivered().isEmpty();
        log.info("POST /chat/api/sessions/{}/interruptions/answer interruption={} approved={} remember={} delivered={}",
                sessionId.value(), interruptionId, approved, remember, delivered);
        return ResponseEntity.ok(UiPatch.of());
    }

    /**
     * Deletes the user message and everything after it, then runs the turn
     * again with the same parts. Sub-agent sessions of the discarded turns
     * are left in place.
     */
    @PostMapping(value = "/sessions/{sessionId}/messages/{seq}/regenerate")
    public ResponseEntity<ai.mindconnect.ui.model.UiPatch> regenerate(@PathVariable("sessionId") String sessionIdValue,
                                                 @PathVariable long seq,
                                                 @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        // Its parts, so an image sent with it is sent again.
        java.util.List<ai.mindconnect.agent.loop.domain.ContentPart> parts = sessionManagement.getMessages(sessionId).stream()
                .filter(m -> m.sequence() == seq)
                .filter(m -> m.message().type() == ai.mindconnect.agent.loop.domain.TurnMessage.Type.USER)
                .map(m -> m.message().content())
                .findFirst()
                .orElse(null);
        String text = parts == null ? null : parts.stream()
                .filter(ai.mindconnect.agent.loop.domain.ContentPart.Text.class::isInstance).map(part -> ((ai.mindconnect.agent.loop.domain.ContentPart.Text) part).text())
                .collect(java.util.stream.Collectors.joining("\n"));
        if (parts == null || (text.isBlank() && parts.size() == 1)) {
            return ResponseEntity.badRequest().build();
        }

        // Inclusive: the turn below adds the user message again.
        try {
            sessionManagement.deleteMessagesFrom(sessionId, seq);
        } catch (IllegalStateException turnUnderWay) {
            return rejected(turnUnderWay);
        }
        log.info("Regenerate session={} from seq={} (deleted to end, re-running turn)", sessionId, seq);

        // The deleted messages leave every page before the turn is drawn: on its stream, ahead of it.
        var session = sessionOpt.get();
        publishPatch(sessionStreams.bus(SessionOwnership.channelOf(sessionId)),
                buildChatPage(session, effective(session)).headerOnly());
        submit(sessionId, parts);
        return ResponseEntity.ok(UiPatch.of());
    }

    /** The drawing of one turn of the chat on the session's stream; nothing for a chat that is gone. */
    private TurnListener drawTurn(SessionId chat, TurnId turn, boolean late) {
        if (sessionService.findSession(chat).isEmpty()) {
            return event -> { };
        }
        var session = sessionManagement.getSession(chat);
        log.info("Drawing turn {} of session {}{}", turn.value(), chat.value(), late ? ", from what is stored" : "");
        var agent = effective(session);
        String channelId = SessionOwnership.channelOf(chat);
        var handle = new ai.mindconnect.chatui.service.ActiveStreams.Handle(channelId, turn,
                agent.definition().name() != null ? agent.definition().name() : "Agent",
                "/chat/sessions/" + chat.value(), java.time.Instant.now(), () -> sessionTurns.cancel(chat));
        activeStreams.register(handle);
        sessionStreams.turnStarted(channelId);
        // With the handle in place: the page of a turn under way, its calls without a result running.
        TurnDrawing drawing = new TurnDrawing(chat, turn, handle, buildChatPage(session, agent));
        if (late) {
            var turns = registry.get(TurnService.class);
            drawing.join(openCalls(turns.getMessages(chat, turn), turn));
            turns.findTurn(turn).filter(Turn::waitsForAnswer).ifPresent(drawing::waiting);
        } else {
            drawing.begin();
        }
        return drawing;
    }

    /** Whether every call the turn made has its result in the store. */
    private boolean callsClosed(SessionId chat, TurnId turn) {
        return ai.mindconnect.agent.loop.domain.TurnHistory.allToolCallDone(
                registry.get(TurnService.class).getMessages(chat, turn));
    }

    /** The chat's page as stored now. */
    private ChatPage storedPage(SessionId chat) {
        var session = sessionManagement.getSession(chat);
        return buildChatPage(session, effective(session));
    }

    /** The calls of a turn that run now, written before anybody drew the turn: their cards came with the stored list. */
    private static List<LiveTask> openCalls(List<TurnMessage> written, TurnId turn) {
        java.util.Set<String> answered = new java.util.HashSet<>();
        written.stream().filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .forEach(message -> message.callId().ifPresent(answered::add));
        List<LiveTask> open = new ArrayList<>();
        for (TurnMessage message : written) {
            for (ai.mindconnect.agent.loop.domain.ToolCall call : message.toolCalls()) {
                if (answered.contains(call.callId())
                        || ai.mindconnect.chatui.ui.component.ToolCallHistory.isSubAgent(call.tool())) continue;
                open.add(new LiveTask(ai.mindconnect.chatui.ui.component.ToolCallHistory.runningCallNodeId(turn,
                        call.callId()), call.callId(), call.toolName(), call.arguments(), null));
            }
        }
        return open;
    }

    /** What waits in the chat to be taken up, as the page is to show it now. */
    private UiPatch waitingList(SessionId chat) {
        return ai.mindconnect.chatui.ui.component.WaitingMessagesComponent.replace(chat,
                sessionTurns.getWaitingMessages(chat));
    }

    /** A message of the user, or what a sub-agent said into the chat, drawn as the history draws it. */
    private static UiPatch userSaid(ChatPage view, SessionId chat, TurnMessage message) {
        return ai.mindconnect.chatui.ui.component.SubAgentMessage.of(message.text())
                .map(said -> view.steeredBySubAgent(said.speaker(), said.bubble()))
                .orElseGet(() -> view.userSaid(MessageComponent.userBubble(chat, message)));
    }

    /** The task of the sub-agent that called this one; {@code null} for one the chat's own turn called. */
    private java.util.UUID callerOf(SessionId subSession) {
        return sessionService.findSession(subSession).flatMap(Session::parentId).map(ChatUiController::taskOf).orElse(null);
    }

    /** Started from the clock, so a restarted server does not reuse ids a page still shows. */
    private static final java.util.concurrent.atomic.AtomicLong LIVE_NODE_SEQ =
            new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());

    private static String liveNodeKey() {
        return Long.toString(LIVE_NODE_SEQ.incrementAndGet(), 36);
    }

    /**
     * The thinking card of the current stretch of reasoning in one scope.
     * The body patch carries the cumulative text, so deltas are folded and go
     * out at most every {@link #PUBLISH_INTERVAL_MS}; the closing patch
     * always carries the whole thought.
     */
    private static final class LiveThinking {
        private static final long PUBLISH_INTERVAL_MS = 120;

        private final String scopeKey;
        private final String scope;
        private final String channelId;
        private final StringBuilder text = new StringBuilder();
        private String nodeId;
        private long startedAt;
        private long lastPublishedAt;

        LiveThinking(String scopeKey, String scope, String channelId) {
            this.scopeKey = scopeKey;
            this.scope = scope;
            this.channelId = channelId;
        }

        /** {@code null} for the top-level agent, else the sub-session id. */
        String scope() {
            return scope;
        }

        String channelId() {
            return channelId;
        }

        boolean open() {
            return nodeId != null;
        }

        String nodeId() {
            return nodeId;
        }

        String text() {
            return text.toString();
        }

        /** Opens a new card; returns its node id. */
        String start() {
            // Never reused: a cancelled turn's card stays on the page.
            nodeId = "task-think-" + scopeKey + "-" + liveNodeKey();
            startedAt = System.currentTimeMillis();
            lastPublishedAt = startedAt;
            text.setLength(0);
            return nodeId;
        }

        /** Adds a delta; true when enough has changed since the last patch to send another. */
        boolean append(String delta) {
            text.append(delta);
            long now = System.currentTimeMillis();
            if (now - lastPublishedAt < PUBLISH_INTERVAL_MS) return false;
            lastPublishedAt = now;
            return true;
        }

        /** Frees the slot for the next stretch. */
        TaskCardComponent close() {
            var card = TaskCardComponent.doneThinking(nodeId, text.toString(),
                    System.currentTimeMillis() - startedAt);
            nodeId = null;
            return card;
        }
    }

    private static final class LiveTask {
        final String nodeId;
        /** The call it shows; {@code null} for a sub-agent. */
        final String callId;
        final String name;
        /** The immediate parent sub-agent's task id; {@code null} for top-level tasks. */
        final java.util.UUID parentTaskId;
        java.util.Map<String, Object> input;   // may be null for sub-agents (no args at start)
        boolean done;
        /** Nobody answered the call's approval within the time limit. */
        boolean approvalTimedOut;
        final long startedAt = System.currentTimeMillis();

        LiveTask(String nodeId, String callId, String name,
                 java.util.Map<String, Object> input, java.util.UUID parentTaskId) {
            this.nodeId = nodeId;
            this.callId = callId;
            this.name = name;
            this.input = input;
            this.parentTaskId = parentTaskId;
        }
    }

    /**
     * One turn of the chat as its page shows it while it runs: the patches that draw it on the
     * session's stream, from its beginning through every wait for an answer to its end, and what they
     * need to know of it — the open cards, the reply so far, whether it waits. Its events and pieces, its
     * waits and its end come one at a time from the session's {@link TurnWatch}, which draws what it asks.
     */
    private final class TurnDrawing implements TurnListener {

        private final SessionId chat;
        private final TurnId turn;
        private final String channelId;
        private final ai.mindconnect.chatui.service.StreamBus bus;
        /** The Stop button, and "running" in the history and on a page rendered meanwhile. */
        private final ai.mindconnect.chatui.service.ActiveStreams.Handle handle;
        /** What shapes the patches: the page of the turn under way, as stored when it began to be drawn. */
        private final ChatPage view;
        /** Never reused: a failed or cancelled turn's nodes stay on the page. */
        private final String turnKey = liveNodeKey();
        private final String typingId;
        private final String pendingId;
        private final StringBuilder reply = new StringBuilder();
        /** Whether the reply bubble is on the page; until then the typing bubble is, while the turn works. */
        private boolean replying;
        private boolean waiting;
        /**
         * Whether the stretch of reply or thought under way was heard from its start. A turn drawn late
         * joins one in the middle: rather than a reply without its beginning it shows the typing bubble
         * until the next stretch, and the stored answer at the end.
         */
        private boolean heardStretch = true;
        /** One thinking card per stretch of reasoning and per scope: the chat's agent, each sub-agent. */
        private final java.util.Map<String, LiveThinking> thinkings = new java.util.HashMap<>();
        /** The tool and sub-agent cards; insertion order is render order. */
        private final java.util.LinkedHashMap<String, LiveTask> tasks = new java.util.LinkedHashMap<>();
        /**
         * Card and list ids are keyed on the durable sub-session id, so a
         * reload mid-run rebuilds the same nodes and later patches still land.
         */
        private final java.util.Map<java.util.UUID, SessionId> taskToSession = new java.util.HashMap<>();
        /** Kept for after the turn: a review is not part of the stored history. */
        private final List<TaskCardComponent> reviewerVerdicts = new ArrayList<>();

        TurnDrawing(SessionId chat, TurnId turn, ai.mindconnect.chatui.service.ActiveStreams.Handle handle,
                    ChatPage view) {
            this.chat = chat;
            this.turn = turn;
            this.handle = handle;
            this.view = view;
            this.channelId = SessionOwnership.channelOf(chat);
            this.typingId = "bot-typing-" + chat.value() + "-" + turnKey;
            this.pendingId = "bot-pending-" + chat.value() + "-" + turnKey;
            this.bus = sessionStreams.bus(channelId);
        }

        /** The turn begins, heard from its first event: the composer shows Stop, the typing bubble comes. */
        void begin() {
            publish(view.streamStart(typingId));
            // A follow-up that begins waits no more.
            publish(waitingList(chat));
            // The catch-up frame until the first token: nothing rendered from history has the bubble.
            sessionStreams.rememberBubble(channelId, json(view.streamTyping(typingId)));
        }

        /**
         * The turn was under way before anybody drew it: the page shows what was stored when it was
         * rendered, so the list is redrawn from what is stored now, the calls under way in it.
         *
         * @param openCalls the cards of those calls, for their results to land on
         */
        void join(List<LiveTask> openCalls) {
            heardStretch = false;
            openCalls.forEach(call -> tasks.put(toolKey(null, call.callId), call));
            publish(view.headerOnly());
            begin();
        }

        @Override
        public void event(TurnEvent event) {
            boolean own = event.sessionId().equals(chat);
            switch (event.event()) {
                case SessionStreamEvent.Resumed resumed -> resumed();
                case SessionStreamEvent.SubAgentStarted started when !own ->
                        subAgentStarted(event.sessionId(), started.agentName());
                case SessionStreamEvent.Other other when own -> review(event);
                // What a capability says about a sub-agent's session is not drawn here.
                case SessionStreamEvent.Other other -> { }
                case StreamEvent told when own -> ownEvent(told);
                case StreamEvent told -> subAgentEvent(event.sessionId(), told);
            }
        }

        @Override
        public void delta(TurnDelta delta) {
            if (delta.sessionId().equals(chat)) {
                ownDelta(delta);
            } else {
                subAgentDelta(delta.sessionId(), delta);
            }
        }

        private void ownDelta(TurnDelta delta) {
            LiveThinking thinking = thinkingFor(null);
            switch (delta.kind()) {
                case THINKING -> {
                    if (heardStretch) {
                        onThinking(thinking, delta.text());
                    }
                }
                case TEXT -> {
                    // Anything that is not more thinking closes the open card of this scope.
                    closeThinking(thinking, true);
                    if (!heardStretch) {
                        return;
                    }
                    reply.append(delta.text());
                    if (!replying) {
                        // Kept as the catch-up frame: every later token is a
                        // REPLACE that would land nowhere without the bubble.
                        sessionStreams.rememberBubble(channelId, publish(view.streamFirstToken(pendingId, typingId)));
                        replying = true;
                    }
                    // Cumulative, so the newest patch alone restores the reply so far.
                    sessionStreams.rememberText(channelId, publish(view.streamToken(pendingId, reply.toString())));
                }
            }
        }

        private void ownEvent(StreamEvent event) {
            // Anything that is not more thinking closes the open card of this scope.
            closeThinking(thinkingFor(null), false);
            if (event instanceof SessionStreamEvent.Steered) {
                // Drawn as the user's message it became: it waits no more.
                publish(waitingList(chat));
            }
            if (event instanceof TurnStreamEvent.MessageWritten written) {
                heardStretch = true;
                TurnMessage message = written.message();
                if (message.type() == TurnMessage.Type.USER) {
                    // The message the turn opens with, one that entered it, or what a sub-agent said into it.
                    publish(userSaid(view, chat, message));
                } else if (message.type() == TurnMessage.Type.TOOL_CALL) {
                    // The message carrying this call carries the thought before it too,
                    // and history renders it: a joiner must not get the live card as well.
                    sessionStreams.forgetCardsStartingWith(channelId, "task-think-" + chat.value() + "-");
                }
                drawToolMessage(message, null);
            }
        }

        /**
         * The turn stands still until somebody answers — its own question, or a sub-agent's it waits
         * for: it does not type meanwhile.
         */
        @Override
        public void waiting(Turn stood) {
            waiting = true;
            if (!replying) {
                publish(view.streamWaiting(typingId));
                sessionStreams.rememberBubble(channelId, null);
            }
        }

        /** Answered — here, in another tab, over REST: the turn works again, its running cards still on the page. */
        private void resumed() {
            if (!waiting) return;
            waiting = false;
            if (!replying) {
                sessionStreams.rememberBubble(channelId, publish(view.streamTyping(typingId)));
            }
        }

        private void subAgentStarted(SessionId subSession, String agentName) {
            java.util.UUID taskId = taskOf(subSession);
            if (tasks.containsKey("sub-" + taskId)) {
                return;
            }
            log.info("sub-agent started: {}", agentName);
            // One the chat's own turn called has no card above it.
            java.util.UUID caller = callerOf(subSession);
            startSubAgentCard(tasks.containsKey("sub-" + caller) ? caller : null, subSession, agentName);
        }

        private void subAgentEvent(SessionId subSession, StreamEvent event) {
            closeThinking(thinkingFor(null), false);
            java.util.UUID taskId = taskOf(subSession);
            LiveTask card = tasks.get("sub-" + taskId);
            if (card == null) {
                return;
            }
            // Same rule as at the top level, in the sub-agent's nested list.
            closeThinking(thinkingFor(scopeOf(taskId)), false);
            switch (event) {
                case TurnStreamEvent.MessageWritten written -> drawToolMessage(written.message(), taskId);
                case SessionStreamEvent.SubAgentDone ended -> {
                    log.info("sub-agent done: {}", card.name);
                    finishSubAgentCard(taskId, ended.text() == null ? "" : ended.text());
                }
                default -> { }
            }
        }

        /** A sub-agent's piece: its thinking shows in its card, its answer comes with its end. */
        private void subAgentDelta(SessionId subSession, TurnDelta delta) {
            closeThinking(thinkingFor(null), false);
            java.util.UUID taskId = taskOf(subSession);
            if (!tasks.containsKey("sub-" + taskId)) {
                return;
            }
            LiveThinking thinking = thinkingFor(scopeOf(taskId));
            if (delta.kind() == TurnDelta.Kind.THINKING) {
                onThinking(thinking, delta.text());
            } else {
                closeThinking(thinking, false);
            }
        }

        private void review(TurnEvent notice) {
            String nodePrefix = "task-reviewer-" + chat.value() + "-" + turnKey + "-";
            notice.as(ResponseReviewPlugin.REVIEW_STARTED).ifPresent(started -> publish(appendCard(null,
                    TaskCardComponent.runningReviewer(nodePrefix + started.reviewer(), started.reviewer()))));
            notice.as(ResponseReviewPlugin.REVIEW_FINISHED).ifPresent(finished -> {
                var verdict = TaskCardComponent.doneReviewer(nodePrefix + finished.reviewer(), finished.reviewer(),
                        finished.verdict().name(), null);
                publish(view.streamTaskUpdate(verdict));
                reviewerVerdicts.add(verdict);
            });
        }

        /**
         * The turn's end, as the turn stands then. A completed one is redrawn from what is stored,
         * and so is a cancelled one — also one stopped while the model wrote, which keeps what it
         * said: the stored list says that it was cancelled. The calls it was stopped with are closed
         * in the store around its end; while some still lack their result, what was drawn stays, and
         * the results bring the stored list ({@link TurnWatch.Drawer#redraw}). A failed one keeps what
         * was drawn and says how it failed; the calls it cut short are closed in the store as a
         * stopped turn's are, and their results bring the stored list too.
         */
        @Override
        public void ended(Turn ended) {
            // First: the page after the turn is one with no turn under way.
            activeStreams.deregister(handle);
            try {
                for (LiveThinking open : thinkings.values()) closeThinking(open, false);
                // What the turn had not taken up when it ended goes on as a follow-up.
                publish(waitingList(chat));
                switch (ended.status()) {
                    case CANCELLED -> {
                        // Stop is the user's choice: no error in the log, no failure in the chat.
                        log.info("Chat turn {} cancelled in session {}", turn.value(), chat.value());
                        publish(callsClosed(chat, turn) ? storedPage(chat).streamDone(typingId)
                                : view.streamCancelled(typingId,
                                        ai.mindconnect.chatui.ui.component.ToolCallHistory.cancelledNotice(turn)));
                    }
                    case FAILED -> {
                        // The failure's own words: where the turn ran, the queue's line says it.
                        String failure = ended.failure().map(TurnFailure::message).orElse("The turn failed");
                        log.debug("Chat turn {} failed in session {}: {}", turn.value(), chat.value(), failure);
                        publish(view.streamError(failure, typingId));
                        bus.publish("error", failure);
                    }
                    default -> {
                        ChatPage done = storedPage(chat);
                        publish(done.streamDone(typingId));
                        // After the rebuild, or it would wipe them.
                        reviewerVerdicts.forEach(verdict -> publish(done.streamTaskStart(verdict)));
                    }
                }
            } catch (RuntimeException e) {
                log.error("Drawing the end of turn {} failed", turn.value(), e);
            } finally {
                // "done" ends the turn, not the stream, and is sent even when the end could not be
                // drawn: without it a subscriber stays streaming.
                bus.publish("done", "");
                sessionStreams.turnEnded(channelId);
            }
        }

        /** Any message other than a tool call, what it asked or its result draws nothing. */
        private void drawToolMessage(TurnMessage message, java.util.UUID parentTaskId) {
            switch (message.type()) {
                // A sub-agent's call shows as the sub-agent's card, as the history shows it.
                case TOOL_CALL -> message.toolCalls().stream()
                        .filter(call -> !ai.mindconnect.chatui.ui.component.ToolCallHistory.isSubAgent(call.tool()))
                        .forEach(call -> startToolCard(parentTaskId, message.turnId(), call));
                case TOOL_RESULT -> finishToolCard(parentTaskId, message);
                // The call's result follows: its card says that nobody answered in time.
                case INTERRUPTION -> {
                    LiveTask asking = tasks.get(toolKey(scopeOf(parentTaskId), message.callId().orElse("")));
                    if (asking != null && message.interruptionTimedOut()) {
                        asking.approvalTimedOut = true;
                    }
                }
                default -> { }
            }
        }

        private void startToolCard(java.util.UUID parentTaskId, TurnId callTurn,
                                   ai.mindconnect.agent.loop.domain.ToolCall call) {
            log.info("tool started: {}", call.toolName());
            String scope = scopeOf(parentTaskId);
            String node = ai.mindconnect.chatui.ui.component.ToolCallHistory.runningCallNodeId(callTurn, call.callId());
            tasks.put(toolKey(scope, call.callId()),
                    new LiveTask(node, call.callId(), call.toolName(), call.arguments(), parentTaskId));
            publish(appendCard(scope, TaskCardComponent.runningTool(node, call.toolName(), call.arguments(),
                    objectMapper)));
        }

        private void finishToolCard(java.util.UUID parentTaskId, TurnMessage result) {
            LiveTask lt = tasks.get(toolKey(scopeOf(parentTaskId), result.callId().orElse("")));
            if (lt == null || lt.done) return;
            lt.done = true;
            boolean failed = Boolean.TRUE.equals(result.metadata().get("failed"));
            log.info("tool {}: {}", failed ? "failed" : "done", lt.name);
            SessionId keptIn = parentTaskId == null ? chat : taskToSession.get(parentTaskId);
            long durationMs = result.duration().map(java.time.Duration::toMillis).orElse(0L);
            publish(view.streamTaskUpdate(TaskCardComponent.finishedTool(lt.nodeId, lt.name,
                    TaskCardComponent.prettyJson(lt.input, objectMapper), new TaskCardComponent.ToolOutcome(
                            result.text(), durationMs, failed, ToolResultDownloadController.url(keptIn, result.id()),
                            lt.approvalTimedOut))));
        }

        /** A call's card within its scope: the call ids of two sub-agents may meet. */
        private static String toolKey(String scope, String callId) {
            return "tool-" + (scope == null ? "top" : scope) + "-" + callId;
        }

        /** Keyed on the sub-session, so a reload rebuilds the identical node. */
        private void startSubAgentCard(java.util.UUID parentTaskId, SessionId subSession, String agentName) {
            java.util.UUID taskId = taskOf(subSession);
            String cardKey = subSession.value();
            taskToSession.put(taskId, subSession);
            String scope = scopeOf(parentTaskId);
            String node = "task-sub-" + cardKey;
            tasks.put("sub-" + taskId, new LiveTask(node, null, agentName, null, parentTaskId));
            // No Input block: SubAgentStarted does not carry the task message.
            publish(appendCard(scope, TaskCardComponent.runningSubAgent(
                    new TaskCardComponent.SubAgentCall(node, agentName, cardKey, ""))));
        }

        private void finishSubAgentCard(java.util.UUID taskId, String text) {
            LiveTask lt = tasks.get("sub-" + taskId);
            if (lt == null) return;
            lt.done = true;
            // Not a REPLACE of the card, which would wipe the streamed children.
            SessionId subSession = taskToSession.get(taskId);
            String tid = subSession != null ? subSession.value() : taskId.toString();
            // No event carries a sub-agent's duration: the card measures from its own start.
            var summary = TaskCardComponent.doneSubAgentSummary(tid, lt.name, System.currentTimeMillis() - lt.startedAt);
            publish(view.streamSubAgentDone(summary, TaskCardComponent.stackId(tid),
                    TaskCardComponent.subAgentAnswer(tid, text)));
        }

        /** {@code null} at top level, else the sub-agent's session id. */
        private String scopeOf(java.util.UUID parentTaskId) {
            if (parentTaskId == null) return null;
            SessionId sid = taskToSession.get(parentTaskId);
            return sid != null ? sid.value() : parentTaskId.toString();
        }

        /** @param scope {@code null} for the top-level conversation, else the parent sub-agent's session id */
        private UiPatch appendCard(String scope, TaskCardComponent card) {
            if (scope == null) {
                return view.streamTaskStart(card);
            }
            return view.streamTaskStartInto(TaskCardComponent.childListId(scope), card);
        }

        /** @param scope {@code null} for the top-level agent, else the sub-session id */
        private LiveThinking thinkingFor(String scope) {
            String key = scope == null ? chat.value() : scope;
            return thinkings.computeIfAbsent(key, k -> new LiveThinking(k, scope, channelId));
        }

        /**
         * Opens the scope's card on the first delta, grows its body afterwards.
         * Nothing persisted holds a thought yet, so a client attaching meanwhile
         * gets the card from the catch-up frames.
         */
        private void onThinking(LiveThinking thinking, String text) {
            if (!thinking.open()) {
                thinking.start();
                thinking.append(text);
                sessionStreams.rememberCard(channelId, thinking.nodeId(), publish(appendCard(thinking.scope(),
                        TaskCardComponent.runningThinking(thinking.nodeId(), thinking.text()))));
                return;
            }
            if (thinking.append(text)) {
                publish(view.streamThinking(thinking.nodeId(), thinking.text()));
                sessionStreams.rememberCard(channelId, thinking.nodeId(), json(appendCard(thinking.scope(),
                        TaskCardComponent.runningThinking(thinking.nodeId(), thinking.text()))));
            }
        }

        /**
         * @param keepForJoiners the thought led to the streaming answer, saved only
         *                       when the turn ends, so a joiner still needs the card;
         *                       a thought that led to a tool call is saved with it
         */
        private void closeThinking(LiveThinking thinking, boolean keepForJoiners) {
            if (!thinking.open()) return;
            String nodeId = thinking.nodeId();
            TaskCardComponent done = thinking.close();
            publish(view.streamTaskUpdate(done));
            if (keepForJoiners) {
                sessionStreams.rememberCard(channelId, nodeId, json(appendCard(thinking.scope(), done)));
            } else {
                sessionStreams.forgetCard(channelId, nodeId);
            }
        }

        /** @return the patch as JSON, for the catch-up */
        private String publish(UiPatch patch) {
            return publishPatch(bus, patch);
        }
    }

    /** Without publishing it; {@code null} if it does not serialise. */
    private String json(UiPatch patch) {
        try {
            return objectMapper.writeValueAsString(patch);
        } catch (Exception e) {
            log.warn("Failed to serialise SSE patch", e);
            return null;
        }
    }

    /** Returns the JSON for the catch-up. */
    private String publishPatch(ai.mindconnect.chatui.service.StreamBus bus, UiPatch patch) {
        return publishPatch(json -> bus.publish("patch", json), patch);
    }

    private String publishPatch(java.util.function.Consumer<String> stream, UiPatch patch) {
        try {
            String json = objectMapper.writeValueAsString(patch);
            stream.accept(json);
            return json;
        } catch (Exception e) {
            log.warn("Failed to publish SSE patch", e);
            return null;
        }
    }

    /** {@code null} on any error: a stats failure must not tear down the page. */
    private WorkingMemory safeMemorySnapshot(SessionId sessionId) {
        try {
            return registry.get(MemoryInspection.class)
                    .inspect(sessionId);
        } catch (Exception e) {
            log.warn("Failed to load working memory for session {}: {}", sessionId, e.getMessage());
            return null;
        }
    }
}
