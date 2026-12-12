package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.chat.ui.component.ChatRenameComponent;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent.ToolState;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Chat UI on Spring: the chat's pages, dialogs and turns under {@code /chat/api}, each refused unless the chat is the caller's. */
@RestController
@RequestMapping("/chat/api")
public class ChatUiController {

    private final SessionOwnership ownership;
    private final ChatShellPage shellPage;
    private final ChatAgentEdit agentEdit;
    private final ChatToolChoice toolChoice;
    private final ChatDirectoryChoice directoryChoice;
    private final ChatComposer composer;
    private final ChatTurnControl turnControl;

    public ChatUiController(SessionOwnership ownership, ChatShellPage shellPage, ChatAgentEdit agentEdit,
                            ChatToolChoice toolChoice, ChatDirectoryChoice directoryChoice, ChatComposer composer,
                            ChatTurnControl turnControl) {
        this.ownership = ownership;
        this.shellPage = shellPage;
        this.agentEdit = agentEdit;
        this.toolChoice = toolChoice;
        this.directoryChoice = directoryChoice;
        this.composer = composer;
        this.turnControl = turnControl;
    }

    @GetMapping({"", "/"})
    public ResponseEntity<UiPage> home(@CurrentUser UserId user) {
        var sessions = shellPage.chats(user);
        var latest = ChatLanding.pick(sessions, ShownChat.last(), shellPage::written)
                .flatMap(id -> ownership.owned(id, user));
        if (latest.isEmpty()) {
            return ResponseEntity.ok(shellPage.emptyPage());
        }
        return ResponseEntity.ok(shell(latest.get(), sessions));
    }

    @PostMapping("/sessions")
    public ResponseEntity<UiPage> createSession(@CurrentUser UserId user) {
        var session = shellPage.create(user);
        return ResponseEntity.ok(shell(session, shellPage.chats(user)));
    }

    @GetMapping("/sessions/{sessionId}/settings")
    public ResponseEntity<UiPatch> settingsDialog(@PathVariable("sessionId") String sessionIdValue,
                                                  @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user, agentEdit::settingsDialog);
    }

    @PostMapping("/sessions/{sessionId}/settings/agent")
    public ResponseEntity<UiPatch> settingsAgentPicked(@PathVariable("sessionId") String sessionIdValue,
                                                       @RequestBody Map<String, Object> raw,
                                                       @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user,
                session -> agentEdit.settingsAgentPicked(session, new FormBody(raw == null ? Map.of() : raw)));
    }

    @PostMapping("/sessions/{sessionId}/settings")
    public ResponseEntity<UiPage> applySettings(@PathVariable("sessionId") String sessionIdValue,
                                                @RequestBody Map<String, Object> raw,
                                                @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user,
                session -> shell(agentEdit.applySettings(session, new FormBody(raw)), shellPage.chats(user)));
    }

    @PostMapping("/sessions/{sessionId}/start-on-current-agent")
    public ResponseEntity<UiPage> startOnCurrentAgent(@PathVariable("sessionId") String sessionIdValue,
                                                      @CurrentUser UserId user) {
        return ownership.owned(SessionId.of(sessionIdValue), user)
                .flatMap(agentEdit::continueOnCurrentAgent)
                .map(forked -> ResponseEntity.ok(shell(forked, shellPage.historyOf(user, forked))))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/sessions/{sessionId}/dirs-dialog")
    public ResponseEntity<UiPatch> dirDialog(@PathVariable SessionId sessionId, @CurrentUser UserId user) {
        return owned(sessionId, user, directoryChoice::dialog);
    }

    @GetMapping("/sessions/{sessionId}/dirs")
    public ResponseEntity<UiPatch> browseDirs(@PathVariable SessionId sessionId,
                                              @RequestParam(required = false) String path,
                                              @CurrentUser UserId user) {
        return owned(sessionId, user, session -> directoryChoice.browse(session, path));
    }

    @PostMapping("/sessions/{sessionId}/dirs/go")
    public ResponseEntity<UiPatch> goDir(@PathVariable SessionId sessionId,
                                         @RequestBody Map<String, Object> raw,
                                         @CurrentUser UserId user) {
        return browseDirs(sessionId, ChatDirectoryChoice.pathOf(raw), user);
    }

    @PostMapping("/sessions/{sessionId}/dirs/use")
    public ResponseEntity<UiPatch> useDir(@PathVariable SessionId sessionId,
                                          @RequestBody Map<String, Object> raw,
                                          @CurrentUser UserId user) {
        return owned(sessionId, user, session -> directoryChoice.use(session, raw));
    }

    @PostMapping("/sessions/{sessionId}/dirs/create")
    public ResponseEntity<UiPatch> createDir(@PathVariable SessionId sessionId,
                                             @RequestBody Map<String, Object> raw,
                                             @CurrentUser UserId user) {
        return owned(sessionId, user, session -> directoryChoice.create(session, raw));
    }

    @PostMapping("/sessions/{sessionId}/dirs/add")
    public ResponseEntity<UiPatch> addDir(@PathVariable SessionId sessionId,
                                          @RequestBody Map<String, Object> raw,
                                          @CurrentUser UserId user) {
        return owned(sessionId, user, session -> directoryChoice.add(session, raw));
    }

    @PostMapping("/sessions/{sessionId}/dirs/remove")
    public ResponseEntity<UiPatch> removeDir(@PathVariable SessionId sessionId,
                                             @RequestParam String path,
                                             @CurrentUser UserId user) {
        return owned(sessionId, user, session -> directoryChoice.remove(session, path));
    }

    @GetMapping("/sessions/{sessionId}/rename")
    public ResponseEntity<UiPatch> renameDialog(@PathVariable("sessionId") String sessionIdValue,
                                                @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user, session -> DialogPatch.open(ChatShellComponent.DIALOG_ID,
                ChatRenameComponent.TITLE, ChatRenameComponent.form(session.id(), session.title().orElse(null))));
    }

    @PostMapping("/sessions/{sessionId}/rename")
    public ResponseEntity<UiPage> rename(@PathVariable("sessionId") String sessionIdValue,
                                         @RequestBody Map<String, Object> raw,
                                         @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user, session ->
                shell(shellPage.rename(session.id(), new FormBody(raw).str("title")), shellPage.chats(user)));
    }

    @PostMapping("/sessions/{sessionId}/delete")
    public ResponseEntity<UiPage> deleteSession(@PathVariable("sessionId") String sessionIdValue,
                                                @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user, session ->
                shell(shellPage.deleteToNewest(session.id(), user), shellPage.chats(user)));
    }

    @ExceptionHandler({IllegalArgumentException.class, TurnRefusedException.class})
    public ResponseEntity<UiPatch> rejected(RuntimeException e) {
        return ResponseEntity.ok(UiPatch.of().toast(
                UiToast.error(e.getMessage() == null ? "Invalid value" : e.getMessage()).title("Not applied")));
    }

    @PostMapping("/agents/{agentId}/sessions")
    public ResponseEntity<UiPage> startSession(@PathVariable("agentId") String agentIdValue,
                                               @CurrentUser UserId user) {
        return startSession(agentIdValue, user, ManagedSession.CHAT);
    }

    public ResponseEntity<UiPage> startSession(String agentIdValue, UserId user, String type) {
        return startSession(agentIdValue, user, type, ChatShellComponent.History.CHAT);
    }

    public ResponseEntity<UiPage> startSession(String agentIdValue, UserId user, String type,
                                               ChatShellComponent.History history) {
        return shellPage.start(AgentId.of(agentIdValue), user, type)
                .map(session -> ResponseEntity.ok(shell(session, shellPage.historyOf(user, session), history)))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/sessions/{sessionId}/attach-dialog")
    public ResponseEntity<UiPatch> attachDialog(@PathVariable("sessionId") String sessionIdValue,
                                                @RequestParam(defaultValue = ChatComposer.ATTACH_FILES) String kind,
                                                @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user, session -> composer.attachDialog(session.id(), kind));
    }

    @GetMapping("/sessions/{sessionId}/tools-dialog")
    public ResponseEntity<UiPatch> toolsDialog(@PathVariable("sessionId") String sessionIdValue,
                                               @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user, toolChoice::toolsDialog);
    }

    @PostMapping("/sessions/{sessionId}/tools")
    public ResponseEntity<UiPatch> setTool(@PathVariable("sessionId") String sessionIdValue,
                                           @RequestParam String tool,
                                           @RequestParam ToolState state,
                                           @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user, session -> toolChoice.setTool(session, tool, state));
    }

    @PostMapping("/sessions/{sessionId}/tools/group")
    public ResponseEntity<UiPatch> setToolGroup(@PathVariable("sessionId") String sessionIdValue,
                                                @RequestParam String group,
                                                @RequestParam ToolState state,
                                                @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user, session -> toolChoice.setToolGroup(session, group, state));
    }

    @GetMapping("/sessions/{sessionId}/subagents-dialog")
    public ResponseEntity<UiPatch> subAgentsDialog(@PathVariable("sessionId") String sessionIdValue,
                                                   @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user, toolChoice::subAgentsDialog);
    }

    @PostMapping("/sessions/{sessionId}/subagents")
    public ResponseEntity<UiPatch> setSubAgent(@PathVariable("sessionId") String sessionIdValue,
                                               @RequestParam String agent,
                                               @RequestParam boolean on,
                                               @CurrentUser UserId user) {
        return owned(SessionId.of(sessionIdValue), user, session -> toolChoice.setSubAgent(session, agent, on));
    }

    @GetMapping("/sessions/{sessionId}/subagents/test-dialog")
    public ResponseEntity<UiPatch> subAgentTestDialog(@PathVariable("sessionId") String sessionIdValue,
                                                      @RequestParam String agent,
                                                      @CurrentUser UserId user) {
        return ownership.owned(SessionId.of(sessionIdValue), user)
                .flatMap(session -> toolChoice.subAgentTestDialog(session.id(), agent))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/sessions/{sessionId}/subagents/test")
    public ResponseEntity<UiPatch> testSubAgent(@PathVariable("sessionId") String sessionIdValue,
                                                @RequestParam String agent,
                                                @RequestBody(required = false) Map<String, Object> raw,
                                                @CurrentUser UserId user) {
        String message = raw == null ? null : new FormBody(raw).str("message");
        return ownership.owned(SessionId.of(sessionIdValue), user)
                .flatMap(session -> toolChoice.testSubAgent(session, agent, message))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/sessions/{sessionId}")
    public ResponseEntity<UiPage> getSession(@PathVariable("sessionId") String sessionIdValue,
                                             @CurrentUser UserId user) {
        return getSession(sessionIdValue, user, ChatShellComponent.History.CHAT);
    }

    public ResponseEntity<UiPage> getSession(String sessionIdValue, UserId user,
                                             ChatShellComponent.History history) {
        return owned(SessionId.of(sessionIdValue), user,
                session -> shell(session, shellPage.historyOf(user, session), history));
    }

    @DeleteMapping("/sessions/{sessionId}/chat")
    public ResponseEntity<Void> cancelChat(@PathVariable("sessionId") String sessionIdValue,
                                           @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (ownership.owned(sessionId, user).isEmpty()) return ResponseEntity.notFound().build();
        return turnControl.cancel(sessionId) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @DeleteMapping("/sessions/{sessionId}/messages")
    public ResponseEntity<UiPatch> deleteMessages(@PathVariable("sessionId") String sessionIdValue,
                                                  @RequestParam long fromSeq,
                                                  @RequestParam long toSeq,
                                                  @CurrentUser UserId user) {
        var session = ownership.owned(SessionId.of(sessionIdValue), user);
        if (session.isEmpty()) return ResponseEntity.notFound().build();
        try {
            return ResponseEntity.ok(turnControl.deleteMessages(session.get(), fromSeq, toSeq));
        } catch (IllegalStateException turnUnderWay) {
            return rejected(turnUnderWay);
        }
    }

    @PostMapping("/sessions/{sessionId}/chat/stream")
    public ResponseEntity<UiPatch> chatStream(@PathVariable("sessionId") String sessionIdValue,
                                              @RequestBody Map<String, Object> raw,
                                              @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        String text = new FormBody(raw).str("message");
        if (text == null || text.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        if (ownership.owned(sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        turnControl.submit(sessionId, text);
        return ResponseEntity.ok(UiPatch.of());
    }

    @PostMapping("/sessions/{sessionId}/interruptions/answer")
    public ResponseEntity<UiPatch> interruptionAnswered(@PathVariable("sessionId") String sessionIdValue,
                                                        @RequestParam String interruptionId,
                                                        @RequestParam(required = false) Boolean approved,
                                                        @RequestParam(required = false) Boolean remember,
                                                        @RequestBody(required = false) Map<String, Object> raw,
                                                        @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (ownership.owned(sessionId, user).isEmpty()) return ResponseEntity.notFound().build();
        String text = raw == null ? null : new FormBody(raw).str("text");
        turnControl.answer(sessionId, interruptionId, approved, remember, text);
        return ResponseEntity.ok(UiPatch.of());
    }

    @PostMapping(value = "/sessions/{sessionId}/messages/{seq}/regenerate")
    public ResponseEntity<UiPatch> regenerate(@PathVariable("sessionId") String sessionIdValue,
                                              @PathVariable long seq,
                                              @CurrentUser UserId user) {
        var session = ownership.owned(SessionId.of(sessionIdValue), user);
        if (session.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        try {
            return turnControl.regenerate(session.get(), seq)
                    ? ResponseEntity.ok(UiPatch.of()) : ResponseEntity.badRequest().build();
        } catch (IllegalStateException turnUnderWay) {
            return rejected(turnUnderWay);
        }
    }

    private <T> ResponseEntity<T> owned(SessionId sessionId, UserId user, Function<ManagedSession, T> answer) {
        return ownership.owned(sessionId, user)
                .map(session -> ResponseEntity.ok(answer.apply(session)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private UiPage shell(ManagedSession session, List<ManagedSession> sessions) {
        return shell(session, sessions, ChatShellComponent.History.CHAT);
    }

    private UiPage shell(ManagedSession session, List<ManagedSession> sessions, ChatShellComponent.History history) {
        return shellPage.page(session, sessions, history, ShownChat.remember(session.id()));
    }
}
