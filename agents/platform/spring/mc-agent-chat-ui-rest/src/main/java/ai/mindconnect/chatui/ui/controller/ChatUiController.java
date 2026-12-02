package ai.mindconnect.chatui.ui.controller;

import java.util.Optional;
import java.nio.file.Path;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.plugin.attachment.Attachment;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.chatui.ui.SessionViewTextFormatter;
import ai.mindconnect.chatui.ui.component.MessageComponent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.agent.trace.port.out.LlmCallTraceRepository;
import ai.mindconnect.chatui.service.SessionOwnership;
import ai.mindconnect.chatui.ui.component.ChatAgent;
import ai.mindconnect.chatui.ui.component.TaskCardComponent;
import ai.mindconnect.chatui.ui.page.ChatPage;
import ai.mindconnect.common.LoggingContext;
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
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

import ai.mindconnect.chatui.ui.component.ChatToolsPickerComponent.ToolState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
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
    private final ai.mindconnect.llm.management.port.out.LlmConfigRepository llmConfigRepository;
    private final ai.mindconnect.agent.tool.port.out.ToolRegistry toolRegistry;
    private final ai.mindconnect.agent.management.directory.WorkingDirBrowser dirBrowser;

    private ai.mindconnect.common.env.EnvVarResolver environment = ai.mindconnect.common.env.EnvVarResolver.system();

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
                             ai.mindconnect.llm.management.port.out.LlmConfigRepository llmConfigRepository,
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
        this.todoListService = todoListService;
        this.objectMapper = objectMapper;
        this.traceRepository = traceRepository;
        this.activeStreams = activeStreams;
        this.sessionStreams = sessionStreams;
        this.hostLinks = hostLinks.getIfAvailable(() -> ai.mindconnect.chatui.ui.ChatHostLinks.NONE);
        this.llmConfigRepository = llmConfigRepository;
        this.toolRegistry = toolRegistry;
    }

    /**
     * Resolves the placeholders in a model the composer's chip shows. Set by method, not by constructor:
     * the constructor's parameter list is frozen by the architecture rules.
     */
    @org.springframework.beans.factory.annotation.Autowired
    void environment(org.springframework.beans.factory.ObjectProvider<ai.mindconnect.common.env.EnvVarResolver> environment) {
        this.environment = environment.getIfAvailable(ai.mindconnect.common.env.EnvVarResolver::system);
    }

    /** Every chat a page listens to is watched for the turns no request of the chat started. */
    @jakarta.annotation.PostConstruct
    void watchSessions() {
        sessionStreams.watchWith(channelId -> SessionOwnership.sessionIdOf(channelId)
                .map(chat -> new ai.mindconnect.chatui.service.TurnWatch(sessionService,
                        registry.get(ai.mindconnect.agent.session.port.in.TurnService.class), chat,
                        (watch, first) -> drawServerTurn(watch, first.turnId().orElseThrow(), first),
                        watch -> sessionTurns.unfinished(watch.chat())
                                .ifPresent(turn -> drawServerTurn(watch, turn, null))))
                .orElse(null));
    }

    /**
     * Draws a turn of the chat that no request here follows — the server's own, such as a background
     * sub-agent's report — on the session's stream, as a submitted turn is drawn: the messages stored
     * so far, then the live rest.
     *
     * @param first the event the turn was heard by; null for a turn found running when a page attached
     */
    private void drawServerTurn(ai.mindconnect.chatui.service.TurnWatch watch, TurnId turn, SessionEvent first) {
        SessionId chat = watch.chat();
        String channelId = SessionOwnership.channelOf(chat);
        if (activeStreams.findHandle(channelId).isPresent() || sessionStreams.isOwnTurn(channelId, turn)) {
            return;
        }
        var session = sessionManagement.find(chat).orElse(null);
        if (session == null) return;
        log.info("Drawing turn {} of session {}, which no request of the chat started", turn.value(), chat.value());
        runTurnStream(session, effective(session), null, true, turn, handler -> watch.follow(turn, first, handler));
    }

    /**
     * The chat ({@link ChatLanding}), or the empty state when the user has
     * none. Never a form: a chat is reconfigured from inside, not before.
     */
    @GetMapping({"", "/"})
    public ResponseEntity<UiPage> home(@CurrentUser UserId user) {
        var sessions = chats(userId(user));
        var latest = ChatLanding.pick(sessions, lastShownChat(), this::written)
                .flatMap(id -> sessionManagement.find(id));
        if (latest.isEmpty()) {
            // A GET creates nothing: a prefetch or two tabs at once would each leave an empty chat behind.
            return ResponseEntity.ok(emptyShell());
        }
        return ResponseEntity.ok(shell(latest.get(), sessions));
    }

    /** A store that cannot say counts the chat as written. */
    private boolean written(ManagedSession chat) {
        try {
            return !sessionManagement.messages(chat.id()).isEmpty();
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
                sessionId, llmConfigRepository.findAll(), selectableAgents(agentId),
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
                : agentManagement.find(AgentId.of(agentId)).orElse(null);
        var effective = effective(session);
        AgentId bound = boundAgentId(session);
        var values = ai.mindconnect.chatui.ui.component.ChatSettingsComponent.valuesFor(picked, bound,
                new ai.mindconnect.chatui.ui.component.ChatSettingsComponent.Values(
                        ChatAgent.model(effective), effective.definition().instructions()),
                new ai.mindconnect.chatui.ui.component.ChatSettingsComponent.Values(
                        orKeep(body.str("llmConfigName"), ChatAgent.model(effective)),
                        orKeep(body.str("systemPrompt"), effective.definition().instructions())));
        var form = new ai.mindconnect.chatui.ui.component.ChatSettingsComponent(
                sessionId, llmConfigRepository.findAll(), selectableAgents(bound),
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
                : agentManagement.find(AgentId.of(agentId))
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
        var saved = sessionManagement.find(sessionId).orElseThrow();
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
        var saved = sessionManagement.find(sessionId).orElseThrow();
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
        var saved = sessionManagement.find(sessionId).orElseThrow();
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
        var saved = sessionManagement.find(sessionId).orElseThrow();
        return ResponseEntity.ok(redrawnPicker(saved, dirBrowser.list(saved.userId().value(),
                        saved.directories().workingDirectory().map(String::valueOf).orElse(null)))
                .toast(ai.mindconnect.ui.model.UiToast.success("Removed " + path).title("Additional directories")));
    }

    /**
     * Starts a turn in the chat and follows it, with the sessions of the sub-agents under it, to its
     * first standstill.
     *
     * @return the turn's answer, see {@link ai.mindconnect.chatui.service.TurnWatch#answerOf}
     */
    private java.util.concurrent.CompletableFuture<String> startTurn(
            SessionId sessionId, List<ai.mindconnect.agent.loop.domain.ContentPart> input,
            SessionEventListener live) {
        return followOwnTurn(sessionId, live, () -> Optional.of(sessionTurns.submit(sessionId, input)))
                .orElseThrow();
    }

    /**
     * Follows the chat's turn {@code starting} sets going to its first standstill, marked as drawn
     * here before it can end, so the session's watch leaves it alone.
     *
     * @return empty when {@code starting} set nothing going
     */
    private Optional<java.util.concurrent.CompletableFuture<String>> followOwnTurn(
            SessionId chat, SessionEventListener live,
            java.util.function.Supplier<Optional<TurnId>> starting) {
        String channelId = SessionOwnership.channelOf(chat);
        return new ai.mindconnect.agent.session.port.in.SubscribedStarter(sessionService,
                registry.get(ai.mindconnect.agent.session.port.in.TurnService.class)).follow(chat, live, () -> {
                    Optional<TurnId> started = starting.get();
                    started.ifPresent(turn -> sessionStreams.ownTurn(channelId, turn));
                    return started;
                }).map(standstill -> standstill.thenApply(ai.mindconnect.chatui.service.TurnWatch::answerOf));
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
                        llmConfigRepository, environment, ChatAgent.model(agent)))
                .withAttachments(sessionFileService.attachments(SessionOwnership.idOf(session)))
                .withAgentCounts(agent, offeredToolNames())
                .withWorkingDir(session.directories().workingDirectory().map(String::valueOf).orElse(null))
                .withDirChoice(workingDirPolicy.allowsChoice());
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
        var current = sessionManagement.find(sessionId).orElseThrow();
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

    /** Every endpoint that addresses a session by id goes through here: an id is not a secret. */
    private java.util.Optional<ManagedSession> ownedSession(
            SessionId sessionId, UserId user) {
        return sessionManagement.find(sessionId)
                .filter(session -> SessionOwnership.owns(session, user));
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
        return sessionManagement.list(UserId.of(userId)).stream()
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
        var chat = buildChatPage(session, agent);
        var appShell = new ai.mindconnect.chatui.ui.component.ChatShellComponent(
                sessions, session, agent.definition().name(), chat.renderContent(), agentIcons())
                .withActivity(runningSessions(sessions))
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
        return agentManagement.findByName(ManagedAgent.DEFAULT_CHAT_AGENT)
                .map(agent -> chatOpener.open(ChatAgent.id(agent), UserId.of(userId), null, null, List.of()))
                .orElseGet(() -> sessionManagement.open(SessionSpec.of(UserId.of(userId), fallbackChatAgent())));
    }

    /** What a chat can do before anyone switches anything on. */
    private static final List<String> DEFAULT_TOOLS = List.of("todo_read", "todo_write");

    private static final int FALLBACK_MAX_ROUNDS = 10;

    /** The standard model, the standard tools, nobody to delegate to. */
    private ai.mindconnect.agent.loop.domain.AgentDefinition fallbackChatAgent() {
        var known = allToolNames();
        String model = defaultLlmConfigName();
        return new ai.mindconnect.agent.loop.domain.AgentDefinition("Chat", "", CHAT_SYSTEM_PROMPT,
                model == null ? ai.mindconnect.agent.loop.domain.ModelSettings.NONE
                        : ai.mindconnect.agent.loop.domain.ModelSettings.ofModel(model),
                DEFAULT_TOOLS.stream().filter(known::contains)
                        .map(name -> ToolBindingId.entry(name))
                        .toList(),
                FALLBACK_MAX_ROUNDS,
                // Its own id, as every agent has one: the tools read whose agent calls them.
                Map.of(AgentDefinition.AGENT_ID, java.util.UUID.randomUUID().toString()))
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
        for (ManagedAgent a : agentManagement.list()) {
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
        return agentManagement.list().stream()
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

    /** {@code agent-default}, a swappable pointer at the default, else the first configured model. */
    private String defaultLlmConfigName() {
        var names = llmConfigRepository.findAll().stream()
                .map(ai.mindconnect.llm.management.domain.LlmConfig::name)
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
        return agentManagement.find(agentId)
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
        return sessionManagement.list(userId).stream()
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
        body.child(ai.mindconnect.chatui.ui.page.ChatPage.attachZone(sessionId, imagesOnly));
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
        var subgroups = new java.util.HashMap<String, String>();
        byGroup.values().forEach(names -> names.forEach(name -> {
            String subgroup = toolRegistry.subgroupOf(name);
            if (subgroup != null && !subgroup.isBlank()) subgroups.put(name, subgroup);
        }));
        return ai.mindconnect.chatui.ui.component.ChatToolsPickerComponent.node(SessionOwnership.idOf(session), byGroup,
                ai.mindconnect.chatui.ui.component.ChatToolsPickerComponent.states(effective), subgroups);
    }

    private java.util.Set<String> offeredToolNames() {
        return ai.mindconnect.chatui.ui.component.ChatToolsPickerComponent.offered(offeredToolsByGroup());
    }

    /**
     * Without the tools the session's plugins offer by themselves: a row for them would be a switch
     * that argues with the sub-agent picker or with Search.
     */
    private java.util.TreeMap<String, java.util.Set<String>> offeredToolsByGroup() {
        var byGroup = new java.util.TreeMap<String, java.util.Set<String>>();
        java.util.Set<String> derived = PluginTool.offeredNames(registry);
        toolRegistry.toolNamesByGroup().forEach((group, names) -> {
            var visible = new java.util.TreeSet<>(names);
            visible.removeAll(derived);
            if (!visible.isEmpty()) byGroup.put(group, visible);
        });
        return byGroup;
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
                ai.mindconnect.chatui.ui.component.ChatToolsPickerComponent.BODY_ID,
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
                ai.mindconnect.chatui.ui.component.ChatToolsPickerComponent.BODY_ID,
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
        return agentManagement.list().stream()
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
        var def = agentManagement.findByName(agent);
        if (def.isEmpty()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(openDialog("Test " + def.get().definition().name(),
                ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.node(
                        sessionId, def.get(), null, null)));
    }

    /**
     * The agent runs in a child session of this chat, as a sub-agent does, so
     * it works in the chat's directories and stays out of the chat history;
     * the session is deleted once the answer is back. A tool that needs
     * approval asks in the chat behind the dialog.
     */
    @PostMapping("/sessions/{sessionId}/subagents/test")
    public ResponseEntity<UiPatch> testSubAgent(@PathVariable("sessionId") String sessionIdValue,
                                                @RequestParam String agent,
                                                @RequestBody(required = false) Map<String, Object> raw,
                                                @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var defOpt = agentManagement.findByName(agent);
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
            SessionSpec spec = sessionManagement.specOn(chat.userId(), def.id()).childOf(chat.id())
                    .withDirectories(chat.directories());
            test = sessionManagement.open(spec);
            // Spares the title generator a call for a session that is gone in a minute.
            sessionManagement.rename(test.id(), "Test: " + def.definition().name());
            String answer = startTurn(SessionOwnership.idOf(test), List.of(new ai.mindconnect.agent.loop.domain.ContentPart.Text(message)),
                    event -> { })
                    .get(SUBAGENT_TEST_TIMEOUT.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
            return ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result.answered(
                    answer, System.currentTimeMillis() - start);
        } catch (java.util.concurrent.TimeoutException e) {
            sessionTurns.cancel(test.id());
            return ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result.failed(
                    "No answer within " + SUBAGENT_TEST_TIMEOUT.toMinutes() + " minutes — if a tool is "
                            + "waiting for approval, it asks in the chat behind this dialog.",
                    System.currentTimeMillis() - start);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (test != null) sessionTurns.cancel(test.id());
            return ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result.failed(
                    "Interrupted", System.currentTimeMillis() - start);
        } catch (java.util.concurrent.ExecutionException | RuntimeException e) {
            Throwable cause = e instanceof java.util.concurrent.ExecutionException && e.getCause() != null
                    ? e.getCause() : e;
            log.warn("Sub-agent test of '{}' failed: {}", def.definition().name(), cause.getMessage());
            return ai.mindconnect.chatui.ui.component.ChatSubAgentTestComponent.Result.failed(
                    cause.getMessage(), System.currentTimeMillis() - start);
        } finally {
            if (test != null) {
                deleteWithSubSessions(SessionOwnership.idOf(test));
            }
        }
    }

    /** Deepest first; best effort. */
    private void deleteWithSubSessions(SessionId sessionId) {
        for (ManagedSession child : sessionManagement.children(sessionId)) {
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
        return sessionManagement.find(session.id()).orElseThrow();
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
        var history = sessionManagement.messages(session.id());
        var memory  = safeMemorySnapshot(SessionOwnership.idOf(session));
        // The registry decides whether a turn streams, so a page rendered mid-turn shows Stop.
        String channelId = ai.mindconnect.chatui.service.SessionOwnership.channelOf(SessionOwnership.idOf(session));
        var handleOpt = activeStreams.findHandle(channelId);
        var page = new ChatPage(session, agent, history, memory, handleOpt.isPresent(),
                (toolCallId, running, in, out) ->
                        buildSubAgentCards(SessionOwnership.idOf(session), toolCallId, running, in, out),
                objectMapper)
                .withModelLabel(ai.mindconnect.chatui.ui.component.ModelLabel.of(
                        llmConfigRepository, environment, ChatAgent.model(agent)))
                .withBubbledApprovals(bubbledApprovalCards(SessionOwnership.idOf(session)))
                .withHostLinks(hostLinks)
                .withOfferedTools(offeredToolNames());
        page.withAttachments(sessionFileService.attachments(SessionOwnership.idOf(session)));
        page.withDirChoice(workingDirPolicy.allowsChoice());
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

    /**
     * The session's open approval questions, its own and its sub-agents', read
     * from the turn that waits for them: answered or cancelled means gone.
     */
    private List<ai.mindconnect.ui.model.UiList.Item> bubbledApprovalCards(SessionId sessionId) {
        return openApprovals(sessionId).stream().map(open -> approvalCard(sessionId, open)).toList();
    }

    private List<Interruption> openApprovals(SessionId sessionId) {
        return sessionTurns.open(sessionId).stream()
                .filter(open -> open.toolApproval().isPresent())
                .toList();
    }

    private ai.mindconnect.ui.model.UiList.Item approvalCard(SessionId sessionId, Interruption interruption) {
        return approvalCard(sessionId, interruption.call().callId(), interruption.call().toolName(),
                interruption.runsWith(), interruption.sessionId(), interruption.approvableForSession());
    }

    /** @param askingSessionId the session whose call waits: the chat's own, or a sub-agent's beneath it */
    private ai.mindconnect.ui.model.UiList.Item approvalCard(SessionId sessionId, String callId,
                                                                    String toolName, Map<String, Object> arguments,
                                                                    String askingSessionId, boolean forSession) {
        String argsJson;
        try {
            argsJson = objectMapper
                    .writerWithDefaultPrettyPrinter()
                    .writeValueAsString(arguments);
        } catch (Exception e) {
            argsJson = String.valueOf(arguments);
        }
        return ai.mindconnect.chatui.ui.component.ApprovalCardComponent.approvalCard(sessionId, callId,
                new ai.mindconnect.chatui.ui.component.ApprovalCardComponent.ApprovalCall(toolName, argsJson, forSession),
                SessionViewTextFormatter.DT_FMT.format(java.time.Instant.now()),
                askingSessionName(sessionId, askingSessionId));
    }

    /** The sub-agent session's name ({@code operator-1}), else its id; {@code null} when the chat's own agent asks. */
    private String askingSessionName(SessionId chat, String askingSessionId) {
        if (askingSessionId == null || askingSessionId.equals(chat.value())) {
            return null;
        }
        return sessionService.find(SessionId.of(askingSessionId))
                .flatMap(Session::subAgentSessionName)
                .orElse(askingSessionId);
    }

    /**
     * Rebuilds the nested sub-agent card tree for one parent tool call on a
     * full page render. Several sessions share one call id in a parallel
     * {@code run_agents} batch. A finished sub-agent without a final answer
     * counts as failed.
     */
    private List<TaskCardComponent> buildSubAgentCards(SessionId parentSessionId, String toolCallId,
                                                       boolean running, String inputJson, String resultText) {
        if (toolCallId == null || toolCallId.isBlank()) return List.of();
        List<ManagedSession> children;
        try {
            children = sessionManagement.children(parentSessionId).stream()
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
                var childAgent = sessionManagement.agentOf(child.id()).map(ManagedAgent::of).orElse(null);
                String agentName = childAgent != null ? childAgent.definition().name() : "sub-agent";
                var childHistory = sessionManagement.messages(child.id());

                // A throwaway component reuses the historic-card grouping, recursing for this child.
                var childComp = new ai.mindconnect.chatui.ui.component.MessageListComponent(
                        SessionOwnership.idOf(child), childAgent, childHistory, null,
                        (tcId, r, in, out) -> buildSubAgentCards(SessionOwnership.idOf(child), tcId, r, in, out),
                        objectMapper);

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
                boolean failed = !running && (lastText == null || lastText.isBlank());
                String answer = (lastText != null && !lastText.isBlank()) ? lastText : resultText;
                // Must match the live stream's id, so a reload mid-run keeps receiving its patches.
                String nodeId = "task-sub-" + SessionOwnership.idOf(child).value();
                cards.add(TaskCardComponent.historicSubAgent(
                        new TaskCardComponent.SubAgentCall(nodeId, agentName,
                                SessionOwnership.idOf(child).value(), childInput),
                        childList,
                        running ? null : new TaskCardComponent.ToolOutcome(answer, 0L, failed, null)));
            } catch (Exception e) {
                log.warn("Failed to build sub-agent card for session {}: {}",
                        SessionOwnership.idOf(child), e.getMessage());
            }
        }
        return cards;
    }

    /** The task a (sub-)session was given. */
    private static String firstUserText(List<ai.mindconnect.agent.management.domain.ManagedMessage> history) {
        return history.stream()
                .filter(m -> m.message().type() == ai.mindconnect.agent.loop.domain.TurnMessage.Type.USER)
                .min(java.util.Comparator.comparingLong(ai.mindconnect.agent.management.domain.ManagedMessage::sequence))
                .map(m -> m.message().text())
                .orElse(null);
    }

    @PostMapping("/sessions/{sessionId}/chat")
    public ResponseEntity<UiPatch> chat(@PathVariable("sessionId") String sessionIdValue,
                                        @RequestBody Map<String, Object> raw,
                                        @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var body    = new FormBody(raw);
        String text = body.str("message");
        if (text == null || text.isBlank()) {
            return ResponseEntity.badRequest().build();
        }

        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        var agentOpt = java.util.Optional.of(effective(sessionOpt.get()));
        if (agentOpt.isEmpty()) return ResponseEntity.notFound().build();
        var agent = agentOpt.get();

        try (var ctx = LoggingContext.session(sessionId, null, agent.definition().name())) {
            startTurn(sessionId, List.of(new ai.mindconnect.agent.loop.domain.ContentPart.Text(text)), event -> { })
                    .join();
        }

        return ResponseEntity.ok(buildChatPage(sessionOpt.get(), agent).chatTurnComplete());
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
        sessionManagement.deleteFrom(sessionId, fromSeq);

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
        var agentOpt = java.util.Optional.of(effective(sessionOpt.get()));
        if (agentOpt.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        return runChatStream(sessionOpt.get(), agentOpt.get(), text, false);
    }

    /**
     * The answer to any approval card; the call id is the whole identity. Where
     * the chat's own turn waits for it and nothing streams on the session, the
     * continuation is drawn as a turn of its own, since a turn's stream ends where
     * it waits; otherwise the stream underway carries it. A stale card delivers
     * nothing and is just removed.
     *
     * <p>Only the card goes, never the whole list: a list rebuilt from history
     * would land on top of the woken tool's live card and wipe it.
     */
    @PostMapping("/sessions/{sessionId}/approval")
    public ResponseEntity<UiPatch> approvalAnswered(@PathVariable("sessionId") String sessionIdValue,
                                                    @RequestParam String callId,
                                                    @RequestParam boolean approved,
                                                    @RequestParam(defaultValue = "once") String scope,
                                                    @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        var sessionOpt = ownedSession(sessionId, user);
        if (sessionOpt.isEmpty()) return ResponseEntity.notFound().build();
        java.util.function.Supplier<Optional<TurnId>> answering = () -> sessionTurns.answerApproval(sessionId,
                callId, approved, "session".equalsIgnoreCase(scope));
        boolean delivered;
        if (activeStreams.findHandle(SessionOwnership.channelOf(sessionId)).isEmpty() && ownTurnWaits(sessionId)) {
            boolean[] answered = {false};
            var session = sessionOpt.get();
            runTurnStream(session, effective(session), null, false, null, handler -> {
                Optional<java.util.concurrent.CompletableFuture<String>> following =
                        followOwnTurn(sessionId, handler, answering);
                answered[0] = following.isPresent();
                return following.orElseGet(() -> java.util.concurrent.CompletableFuture.completedFuture(""));
            });
            delivered = answered[0];
        } else {
            delivered = answering.get().isPresent();
        }
        log.info("POST /chat/api/sessions/{}/approval call={} approved={} scope={} delivered={}",
                sessionId.value(), callId, approved, scope, delivered);
        return ResponseEntity.ok(ai.mindconnect.chatui.ui.component.MessageListComponent.removeApprovalCard(callId));
    }

    /** Whether the chat's own turn stands still, waiting for an answer. */
    private boolean ownTurnWaits(SessionId chat) {
        var turns = registry.get(ai.mindconnect.agent.session.port.in.TurnService.class);
        return turns.unfinishedTurn(chat).filter(ai.mindconnect.agent.session.domain.Turn::waitsForAnswer).isPresent();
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
        var agentOpt = java.util.Optional.of(effective(sessionOpt.get()));
        if (agentOpt.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        // Its parts, so an image sent with it is sent again.
        java.util.List<ai.mindconnect.agent.loop.domain.ContentPart> parts = sessionManagement.messages(sessionId).stream()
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
        sessionManagement.deleteFrom(sessionId, seq);
        log.info("Regenerate session={} from seq={} (deleted to end, re-running turn)", sessionId, seq);

        // initialRefresh: the deleted messages leave the DOM before the turn streams.
        var session = sessionOpt.get();
        return runTurnStream(session, agentOpt.get(), parts, true, null,
                handler -> startTurn(SessionOwnership.idOf(session), parts, handler));
    }

    /**
     * The user bubble as the message will be stored, by the same rules the
     * runtime applies, so attachments show before the answer rather than after
     * the turn.
     */
    private String userBubble(ManagedSession session, java.util.List<ai.mindconnect.agent.loop.domain.ContentPart> parts) {
        var id = session.id();
        var history = sessionManagement.messages(id).stream()
                .map(ai.mindconnect.agent.management.domain.ManagedMessage::message).toList();
        var attached = Attachment.of(
                sessionManagement.find(id).orElseThrow().metadata());
        return ai.mindconnect.chatui.ui.component.MessageComponent.userBubble(SessionOwnership.idOf(session),
                AttachmentPlugin.userMessage(
                        attached, history, parts, Map.of()));
    }

    /** @param initialRefresh push a full message-list refresh before the turn starts */
    private ResponseEntity<ai.mindconnect.ui.model.UiPatch> runChatStream(ManagedSession session,
                                                                          ManagedAgent agent,
                                                                          String text, boolean initialRefresh) {
        return runTurnStream(session, agent, List.of(new ai.mindconnect.agent.loop.domain.ContentPart.Text(text)), initialRefresh, null,
                handler -> startTurn(SessionOwnership.idOf(session), List.of(new ai.mindconnect.agent.loop.domain.ContentPart.Text(text)), handler));
    }

    /**
     * Publishes a turn's patches on the session's bus.
     *
     * @param userParts echoed as a user bubble; {@code null} for a turn nobody typed into this chat
     * @param serverTurn a turn no request of the chat started, drawn only while nothing else streams
     *                   on the session; {@code null} for a turn this request starts
     */
    private ResponseEntity<ai.mindconnect.ui.model.UiPatch> runTurnStream(ManagedSession session,
                                                                          ManagedAgent agent,
                                                                          java.util.List<ai.mindconnect.agent.loop.domain.ContentPart> userParts,
                                                                          boolean initialRefresh,
                                                                          TurnId serverTurn,
                                                                          java.util.function.Function<SessionEventListener, java.util.concurrent.CompletableFuture<String>> turnStarter) {
        SessionId sessionId = SessionOwnership.idOf(session);
        // Channel id == the message list's id, so every client resolves the same stream.
        String channelId = ai.mindconnect.chatui.service.SessionOwnership.channelOf(sessionId);
        String returnHref = "/chat/sessions/" + sessionId.value();
        String streamLabel = agent.definition().name() != null ? agent.definition().name() : "Agent";
        // Never reused: a failed or cancelled turn's nodes stay on the page.
        String turnKey = liveNodeKey();
        String pendingId  = "bot-pending-"  + sessionId.value() + "-" + turnKey;
        String typingId   = "bot-typing-"   + sessionId.value() + "-" + turnKey;

        // Built once from the pre-turn history; the final refresh rebuilds from what was persisted.
        ChatPage liveView = buildChatPage(session, agent);

        // The turn publishes into the session's stream, which every client is
        // attached to, the submitter included: one path for everyone, and this
        // request returns as soon as the turn is queued.
        var bus = sessionStreams.bus(channelId);

        // So the page renderer and /chat/api/streams see that the session streams.
        var handle = new ai.mindconnect.chatui.service.ActiveStreams.Handle(
                channelId,
                streamLabel,
                returnHref,
                java.time.Instant.now(),
                () -> sessionTurns.cancel(sessionId),
                bus);
        if (serverTurn == null) {
            activeStreams.register(handle);
        } else if (!activeStreams.registerIfAbsent(handle)) {
            return ResponseEntity.ok(ai.mindconnect.ui.model.UiPatch.of());
        } else if (sessionStreams.isOwnTurn(channelId, serverTurn)) {
            // A request of the chat followed this turn and let it go between the two looks.
            activeStreams.deregister(handle);
            return ResponseEntity.ok(ai.mindconnect.ui.model.UiPatch.of());
        }
        sessionStreams.turnStarted(channelId);

        if (initialRefresh) {
            publishPatch(bus, liveView.headerOnly());
        }

        if (userParts != null) {
            publishPatch(bus, liveView.streamStart(userBubble(session, userParts), typingId));
            // The catch-up frame until the first token: nothing rendered from history has the bubble.
            sessionStreams.rememberBubble(channelId, json(liveView.streamTyping(typingId)));
        } else {
            publishPatch(bus, liveView.streamResume());
        }

        StringBuilder cumulativeText = new StringBuilder();
        final boolean[] pendingAppended = new boolean[]{false};
        // One thinking card per stretch of reasoning and per scope (the
        // top-level agent, each running sub-agent), closed by whatever the
        // thought led to.
        java.util.Map<String, LiveThinking> thinkings = new java.util.HashMap<>();

        LiveTurn live = new LiveTurn(liveView, bus);
        // One event at a time: parallel sub-agents deliver events from several
        // workers at once, and the live state lives in plain maps and fields.
        final Object liveLock = new Object();
        Consumer<StreamEvent> onEvent = event -> {
            synchronized (liveLock) {
                // Anything that is not more thinking closes the open card of this scope.
                LiveThinking thinking = thinkingFor(thinkings, sessionId, null);
                if (!(event instanceof TurnStreamEvent.Thinking)) {
                    closeThinking(thinking, liveView, bus, event instanceof TurnStreamEvent.TextDelta);
                }
                switch (event) {
                    case TurnStreamEvent.Thinking reasoning ->
                        onThinking(thinking, null, reasoning.text(), liveView, bus);
                    case TurnStreamEvent.TextDelta text -> {
                        cumulativeText.append(text.text());
                        if (!pendingAppended[0]) {
                            // Kept as the catch-up frame: every later token is a
                            // REPLACE that would land nowhere without the bubble.
                            sessionStreams.rememberBubble(channelId,
                                    publishPatch(bus, liveView.streamFirstToken(pendingId, typingId)));
                            pendingAppended[0] = true;
                        }
                        // Cumulative, so the newest patch alone restores the reply so far.
                        sessionStreams.rememberText(channelId,
                                publishPatch(bus, liveView.streamToken(pendingId, cumulativeText.toString())));
                    }
                    case SessionStreamEvent.Steered steered -> publishPatch(bus,
                            ai.mindconnect.chatui.ui.component.SubAgentMessage.of(steered.text())
                                    .map(said -> liveView.steeredBySubAgent(said.speaker(), said.bubble()))
                                    .orElseGet(() -> liveView.steered(MessageComponent.userBubble(
                                            SessionOwnership.idOf(session), TurnMessage.user(steered.text())))));
                    case TurnStreamEvent.MessageWritten appended -> {
                        if (appended.message().type() == TurnMessage.Type.TOOL_CALL) {
                            // The message carrying this call carries the thought before it too,
                            // and history renders it: a joiner must not get the live card as well.
                            sessionStreams.forgetCardsStartingWith(channelId,
                                    "task-think-" + sessionId.value() + "-");
                        }
                        drawToolMessage(appended.message(), null, live);
                    }
                    default -> { }
                }
            }
        };
        java.util.function.BiConsumer<SessionId, String> onSubAgentStarted = (subSession, agentName) -> {
            synchronized (liveLock) {
                java.util.UUID taskId = taskOf(subSession);
                if (live.tasks.containsKey("sub-" + taskId)) {
                    return;
                }
                log.info("sub-agent started: {}", agentName);
                // One the chat's own turn called has no card above it.
                java.util.UUID caller = sessionService.find(subSession)
                        .flatMap(Session::parentId)
                        .map(ChatUiController::taskOf).orElse(null);
                startSubAgentCard(live, live.tasks.containsKey("sub-" + caller) ? caller : null,
                        subSession, agentName);
            }
        };
        java.util.function.BiConsumer<SessionId, StreamEvent> onSubAgentEvent =
                (subSession, event) -> {
            synchronized (liveLock) {
                closeThinking(thinkingFor(thinkings, sessionId, null), liveView, bus, false);
                java.util.UUID taskId = taskOf(subSession);
                LiveTask card = live.tasks.get("sub-" + taskId);
                if (card == null) {
                    return;
                }
                String agentName = card.name;
                // Same rule as at the top level, in the sub-agent's nested list.
                String scope = scopeOf(taskId, live.taskToSession);
                LiveThinking thinking = thinkingFor(thinkings, sessionId, scope);
                if (!(event instanceof TurnStreamEvent.Thinking)) {
                    closeThinking(thinking, liveView, bus, false);
                }
                switch (event) {
                    case TurnStreamEvent.Thinking reasoning ->
                        onThinking(thinking, scope, reasoning.text(), liveView, bus);
                    case TurnStreamEvent.MessageWritten appended ->
                        drawToolMessage(appended.message(), taskId, live);
                    case SessionStreamEvent.SubAgentDone ended -> {
                        log.info("sub-agent done: {}", agentName);
                        finishSubAgentCard(live, taskId, ended.text() == null ? "" : ended.text());
                    }
                    default -> { }
                }
            }
        };
        List<TaskCardComponent> reviewerVerdicts = new ArrayList<>();
        Consumer<SessionEvent> onReview = notice -> {
            String nodePrefix = "task-reviewer-" + sessionId.value() + "-" + turnKey + "-";
            synchronized (liveLock) {
                notice.as(ResponseReviewPlugin.REVIEW_STARTED).ifPresent(started -> publishPatch(bus, appendCard(liveView,
                        null, TaskCardComponent.runningReviewer(nodePrefix + started.reviewer(), started.reviewer()))));
                notice.as(ResponseReviewPlugin.REVIEW_FINISHED).ifPresent(finished -> {
                    var verdict = TaskCardComponent.doneReviewer(nodePrefix + finished.reviewer(), finished.reviewer(),
                            finished.verdict().name(), null);
                    publishPatch(bus, liveView.streamTaskUpdate(verdict));
                    // Kept for after the turn: a review is not part of the stored history.
                    reviewerVerdicts.add(verdict);
                });
            }
        };
        Consumer<TurnInterruptionEvent.ApprovalRequested> asked = approval -> {
            synchronized (liveLock) {
                closeThinking(thinkingFor(thinkings, sessionId, null), liveView, bus, false);
                // Durable already; this is the live mirror.
                publishPatch(bus, liveView.appendApprovalCard(approvalCard(sessionId, approval.interruptionId(),
                        approval.toolName(), approval.arguments(), approval.originSessionId(), approval.forSession())));
            }
        };
        // Answered here, in another client, or by nobody in time: the card goes wherever it stands.
        Consumer<SessionStreamEvent.ApprovalResolved> resolved = resolution -> {
            synchronized (liveLock) {
                publishPatch(bus, liveView.approvalResolved(resolution.interruptionId(),
                        resolution.resolution() == SessionStreamEvent.ApprovalResolved.Resolution.TIMED_OUT));
            }
        };
        SessionId chat = sessionId;
        java.util.concurrent.CompletableFuture<String> answer = turnStarter.apply(event -> {
            boolean own = event.sessionId().equals(chat);
            switch (event.event()) {
                // Whoever asks, the card stands in this chat.
                case TurnInterruptionEvent.ApprovalRequested approval -> asked.accept(approval);
                case SessionStreamEvent.ApprovalResolved resolution -> resolved.accept(resolution);
                case SessionStreamEvent.SubAgentStarted started when !own ->
                    onSubAgentStarted.accept(event.sessionId(), started.agentName());
                case SessionStreamEvent.Other other when own -> onReview.accept(event);
                // What a capability says about a sub-agent's session is not drawn here.
                case SessionStreamEvent.Other other -> { }
                case StreamEvent told when own -> onEvent.accept(told);
                case StreamEvent told -> onSubAgentEvent.accept(event.sessionId(), told);
            }
        });

        answer.whenComplete((response, error) -> {
            if (error != null) {
                Throwable cause = (error.getCause() != null) ? error.getCause() : error;
                // Stop is the user's choice: no error in the log, no failure in the chat.
                boolean cancelled = cause instanceof java.util.concurrent.CancellationException;
                if (cancelled) {
                    log.info("SSE chat turn cancelled in session {}", chat.value());
                } else {
                    // The failure came as the turn's event, its words only: where the turn ran, the
                    // queue's line says it, and a fault is logged with its stack.
                    log.debug("SSE chat turn failed in session {}: {}", chat.value(), cause.getMessage());
                }
                // A failed turn reaches every client as an error frame and a done
                // frame on the session stream.
                String message = cause.getMessage() != null ? cause.getMessage() : cause.toString();
                try {
                    // No result event comes any more for what the failure cut short.
                    synchronized (liveLock) {
                        for (LiveThinking open : thinkings.values()) closeThinking(open, liveView, bus, false);
                        failOpenTasks(live,
                                cancelled
                                        ? "Cancelled by user before the tool finished"
                                        : "The turn failed before the tool finished: " + message);
                    }
                    publishPatch(bus, cancelled
                            ? liveView.streamCancelled(typingId)
                            : liveView.streamError(message, typingId));
                } catch (Exception ignored) {}
                if (!cancelled) {
                    try {
                        bus.publish("error", message);
                    } catch (Exception ignored) {}
                }
                try {
                    // "done" says the turn is over, not that it succeeded; the
                    // stream outlives the turn, so nothing else would end it.
                    bus.publish("done", "");
                } catch (Exception ignored) {}
                // The stream stays open: it belongs to the session. Only the
                // running-turn entry goes, so the next render shows Send.
                activeStreams.deregister(handle);
                sessionStreams.turnEnded(channelId);
                return;
            }
            try {
                ChatPage finalView = buildChatPage(session, agent);
                publishPatch(bus, finalView.streamDone(typingId));
                // After the rebuild, or it would wipe them.
                synchronized (liveLock) {
                    for (TaskCardComponent verdict : reviewerVerdicts) {
                        publishPatch(bus, finalView.streamTaskStart(verdict));
                    }
                }
            } catch (Exception e) {
                log.error("SSE chat finalize error", e);
            } finally {
                // "done" ends the turn, not the stream. Sent even when the final
                // page could not be built: without it a subscriber stays streaming.
                try {
                    bus.publish("done", "");
                } catch (Exception e) {
                    log.debug("SSE chat done not delivered: {}", e.getMessage());
                }
                activeStreams.deregister(handle);
                sessionStreams.turnEnded(channelId);
            }
        });

        // The output travels on the session stream this client already reads.
        return ResponseEntity.ok(ai.mindconnect.ui.model.UiPatch.of());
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

    /** @param scope {@code null} for the top-level agent, else the sub-session id */
    private static LiveThinking thinkingFor(java.util.Map<String, LiveThinking> thinkings,
                                            SessionId sessionId, String scope) {
        String key = scope == null ? sessionId.value() : scope;
        return thinkings.computeIfAbsent(key, k -> new LiveThinking(k, scope,
                ai.mindconnect.chatui.service.SessionOwnership.channelOf(sessionId)));
    }

    /**
     * Opens the scope's card on the first delta, grows its body afterwards.
     * Nothing persisted holds a thought yet, so a client attaching meanwhile
     * gets the card from the catch-up frames.
     */
    private void onThinking(LiveThinking thinking, String scope, String text, ChatPage liveView,
                            ai.mindconnect.chatui.service.StreamBus bus) {
        if (!thinking.open()) {
            thinking.start();
            thinking.append(text);
            sessionStreams.rememberCard(thinking.channelId(), thinking.nodeId(), publishPatch(bus, appendCard(liveView, scope,
                    TaskCardComponent.runningThinking(thinking.nodeId(), thinking.text()))));
            return;
        }
        if (thinking.append(text)) {
            publishPatch(bus, liveView.streamThinking(thinking.nodeId(), thinking.text()));
            sessionStreams.rememberCard(thinking.channelId(), thinking.nodeId(), json(appendCard(liveView, scope,
                    TaskCardComponent.runningThinking(thinking.nodeId(), thinking.text()))));
        }
    }

    /**
     * @param keepForJoiners the thought led to the streaming answer, saved only
     *                       when the turn ends, so a joiner still needs the card;
     *                       a thought that led to a tool call is saved with it
     */
    private void closeThinking(LiveThinking thinking, ChatPage liveView,
                               ai.mindconnect.chatui.service.StreamBus bus, boolean keepForJoiners) {
        if (!thinking.open()) return;
        String nodeId = thinking.nodeId();
        TaskCardComponent done = thinking.close();
        publishPatch(bus, liveView.streamTaskUpdate(done));
        if (keepForJoiners) {
            sessionStreams.rememberCard(thinking.channelId(), nodeId, json(appendCard(liveView, thinking.scope(), done)));
        } else {
            sessionStreams.forgetCard(thinking.channelId(), nodeId);
        }
    }

    private static final class LiveTask {
        final String nodeId;
        final String name;
        final boolean isSubAgent;
        /** The immediate parent sub-agent's task id; {@code null} for top-level tasks. */
        final java.util.UUID parentTaskId;
        java.util.Map<String, Object> input;   // may be null for sub-agents (no args at start)
        String output;
        boolean done;
        final long startedAt = System.currentTimeMillis();

        LiveTask(String nodeId, String name, boolean isSubAgent,
                 java.util.Map<String, Object> input, java.util.UUID parentTaskId) {
            this.nodeId = nodeId;
            this.name = name;
            this.isSubAgent = isSubAgent;
            this.input = input;
            this.parentTaskId = parentTaskId;
        }
    }

    /**
     * The tool and sub-agent cards of one streaming turn, and where their
     * patches go: the page that shapes them and the stream that carries them.
     */
    private static final class LiveTurn {
        final ChatPage view;
        final ai.mindconnect.chatui.service.StreamBus bus;
        /** Insertion order is render order. */
        final java.util.LinkedHashMap<String, LiveTask> tasks = new java.util.LinkedHashMap<>();
        /**
         * Card and list ids are keyed on the durable sub-session id, so a
         * reload mid-run rebuilds the same nodes and later patches still land.
         */
        final java.util.Map<java.util.UUID, SessionId> taskToSession =
                new java.util.concurrent.ConcurrentHashMap<>();
        String openTaskNodeId;

        LiveTurn(ChatPage view, ai.mindconnect.chatui.service.StreamBus bus) {
            this.view = view;
            this.bus = bus;
        }
    }

    /** Any message other than a tool call or result draws nothing. */
    private void drawToolMessage(TurnMessage message, java.util.UUID parentTaskId, LiveTurn live) {
        switch (message.type()) {
            // One card per call; a message with several calls announces the first,
            // the rest show with their results.
            case TOOL_CALL -> message.toolCalls().stream().findFirst().ifPresent(call -> {
                log.info("tool started: {}", call.toolName());
                startToolCard(live, parentTaskId, call.toolName(), call.arguments());
            });
            case TOOL_RESULT -> {
                String toolName = String.valueOf(message.metadata().getOrDefault("toolName", "tool"));
                boolean failed = Boolean.TRUE.equals(message.metadata().get("failed"));
                log.info("tool {}: {}", failed ? "failed" : "done", toolName);
                SessionId keptIn = parentTaskId == null ? live.view.sessionId() : live.taskToSession.get(parentTaskId);
                long durationMs = message.metadata().get("durationMs") instanceof Number measured
                        ? measured.longValue() : 0;
                finishToolCard(live, parentTaskId, toolName, new TaskCardComponent.ToolOutcome(message.text(),
                        durationMs, failed, ToolResultDownloadController.url(keptIn, message.id())));
            }
            default -> { }
        }
    }

    /** {@code null} at top level. */
    private static String scopeOf(java.util.UUID parentTaskId,
                                  java.util.Map<java.util.UUID, SessionId> taskToSession) {
        if (parentTaskId == null) return null;
        SessionId sid = taskToSession.get(parentTaskId);
        return sid != null ? sid.value() : parentTaskId.toString();
    }

    /** Started from the clock, so a restarted server does not reuse ids a page still shows. */
    private static final java.util.concurrent.atomic.AtomicLong LIVE_NODE_SEQ =
            new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());

    private static String liveNodeKey() {
        return Long.toString(LIVE_NODE_SEQ.incrementAndGet(), 36);
    }

    private void startToolCard(LiveTurn live, java.util.UUID parentTaskId, String toolName,
                               java.util.Map<String, Object> arguments) {
        String scope = scopeOf(parentTaskId, live.taskToSession);
        // Never reused: a cancelled turn's card stays on the page.
        String key  = "tool-" + (scope == null ? "top" : scope) + "-" + liveNodeKey() + "-" + toolName;
        String node = "task-" + key;
        live.tasks.put(key, new LiveTask(node, toolName, false, arguments, parentTaskId));
        live.openTaskNodeId = null;
        var card = TaskCardComponent.runningTool(node, toolName, arguments, objectMapper);
        publishPatch(live.bus, appendCard(live.view, scope, card));
        live.openTaskNodeId = node;
    }

    private void finishToolCard(LiveTurn live, java.util.UUID parentTaskId, String toolName,
                                TaskCardComponent.ToolOutcome outcome) {
        LiveTask lt = findOpenTool(live.tasks, toolName, parentTaskId);
        if (lt == null) return;
        lt.output = outcome.output();
        lt.done = true;
        var card = TaskCardComponent.finishedTool(lt.nodeId, toolName,
                TaskCardComponent.prettyJson(lt.input, objectMapper), outcome);
        publishPatch(live.bus, live.view.streamTaskUpdate(card));
        if (lt.nodeId.equals(live.openTaskNodeId)) live.openTaskNodeId = null;
    }

    /**
     * Innermost first. When the turn fails or is cancelled the tool's own
     * result event never comes (the cancel stub goes to the store, not the
     * stream), so the card would spin until a reload.
     */
    private void failOpenTasks(LiveTurn live, String reason) {
        var open = new java.util.ArrayList<>(live.tasks.entrySet());
        java.util.Collections.reverse(open);
        for (var e : open) {
            LiveTask lt = e.getValue();
            if (lt.done) continue;
            lt.done = true;
            long durationMs = System.currentTimeMillis() - lt.startedAt;
            if (lt.isSubAgent) {
                java.util.UUID taskId = java.util.UUID.fromString(e.getKey().substring("sub-".length()));
                SessionId subSession = live.taskToSession.get(taskId);
                String tid = subSession != null ? subSession.value() : taskId.toString();
                publishPatch(live.bus, live.view.streamSubAgentDone(
                        TaskCardComponent.failedSubAgentSummary(tid, lt.name),
                        TaskCardComponent.stackId(tid),
                        TaskCardComponent.subAgentAnswer(tid, reason)));
            } else {
                publishPatch(live.bus, live.view.streamTaskUpdate(
                        TaskCardComponent.finishedTool(lt.nodeId, lt.name,
                                TaskCardComponent.prettyJson(lt.input, objectMapper),
                                new TaskCardComponent.ToolOutcome(reason, durationMs, true, null))));
            }
        }
    }

    /** Keyed on the sub-session, so a reload rebuilds the identical node. */
    private void startSubAgentCard(LiveTurn live, java.util.UUID parentTaskId, SessionId subSession,
                                   String agentName) {
        java.util.UUID taskId = taskOf(subSession);
        String cardKey = subSession.value();
        live.taskToSession.put(taskId, subSession);
        String scope = scopeOf(parentTaskId, live.taskToSession);
        String node  = "task-sub-" + cardKey;
        live.tasks.put("sub-" + taskId, new LiveTask(node, agentName, true, null, parentTaskId));
        live.openTaskNodeId = null;
        // No Input block: SubAgentStarted does not carry the task message.
        var card = TaskCardComponent.runningSubAgent(
                new TaskCardComponent.SubAgentCall(node, agentName, cardKey, ""));
        publishPatch(live.bus, appendCard(live.view, scope, card));
        live.openTaskNodeId = node;
    }

    private void finishSubAgentCard(LiveTurn live, java.util.UUID taskId, String text) {
        LiveTask lt = live.tasks.get("sub-" + taskId);
        if (lt == null) return;
        lt.done = true;
        // Not a REPLACE of the card, which would wipe the streamed children.
        SessionId subSession = live.taskToSession.get(taskId);
        String tid = subSession != null ? subSession.value() : taskId.toString();
        // No event carries a sub-agent's duration: the card measures from its own start.
        var summary = TaskCardComponent.doneSubAgentSummary(tid, lt.name, System.currentTimeMillis() - lt.startedAt);
        var answer = TaskCardComponent.subAgentAnswer(tid, text);
        publishPatch(live.bus, live.view.streamSubAgentDone(summary, TaskCardComponent.stackId(tid), answer));
        if (lt.nodeId.equals(live.openTaskNodeId)) live.openTaskNodeId = null;
    }

    /** @param scope {@code null} for the top-level conversation, else the parent sub-agent's session id */
    private UiPatch appendCard(ChatPage liveView, String scope, TaskCardComponent card) {
        if (scope == null) {
            return liveView.streamTaskStart(card);
        }
        return liveView.streamTaskStartInto(TaskCardComponent.childListId(scope), card);
    }

    /** The most recently started one wins when several are running. */
    private static LiveTask findOpenTool(java.util.LinkedHashMap<String, LiveTask> live,
                                          String toolName, java.util.UUID parentTaskId) {
        LiveTask candidate = null;
        for (var e : live.entrySet()) {
            LiveTask lt = e.getValue();
            if (lt.isSubAgent || lt.done) continue;
            if (!lt.name.equals(toolName)) continue;
            if (!java.util.Objects.equals(lt.parentTaskId, parentTaskId)) continue;
            candidate = lt;
        }
        return candidate;
    }

    private void sendPatch(SseEmitter emitter, UiPatch patch) {
        try {
            String json = objectMapper.writeValueAsString(patch);
            emitter.send(SseEmitter.event().name("patch").data(json));
        } catch (Exception e) {
            log.warn("Failed to send SSE patch", e);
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
        try {
            String json = objectMapper.writeValueAsString(patch);
            bus.publish("patch", json);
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
