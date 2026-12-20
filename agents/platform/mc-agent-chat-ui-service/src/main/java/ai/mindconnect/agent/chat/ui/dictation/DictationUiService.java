package ai.mindconnect.agent.chat.ui.dictation;

import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionService;
import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.plugin.llm.AgentVoiceSetting;
import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.component.ChatMessageField;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiUploaded;
import ai.mindconnect.ui.endpoint.UiUploadedFile;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.Optional;

/**
 * Chat UI dictation: turns a recording into text in the composer of the caller's own chat, after what was typed,
 * with the speech-to-text config of the chat's agent, else the one named like the transcription API's default;
 * nothing is sent on the speaker's behalf.
 */
@UiEndpoint(name = "Dictation", value = DictationUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class DictationUiService {

    public static final String API = "/chat/sessions/{sessionId}/voice";

    public static final String CONFIG_NAME = TranscriptionService.DEFAULT_CONFIG_NAME;

    private static final Logger log = LoggerFactory.getLogger(DictationUiService.class);

    private final Optional<LlmTranscriptionGateway> transcription;
    private final SessionOwnership ownership;
    private final RunningTurnStreamRegistry runningTurnStreamRegistry;
    private final LlmConfigService llmConfigService;
    private final ChatComposer composer;

    public DictationUiService(Optional<LlmTranscriptionGateway> transcription, SessionOwnership ownership,
                              RunningTurnStreamRegistry runningTurnStreamRegistry, LlmConfigService llmConfigService,
                              ChatComposer composer) {
        this.composer = composer;
        this.transcription = transcription;
        this.ownership = ownership;
        this.runningTurnStreamRegistry = runningTurnStreamRegistry;
        this.llmConfigService = llmConfigService;
    }

    @UiPost("/transcribe")
    public UiResponse transcribe(String sessionId, @UiUploaded(value = "audio", required = true) UiUploadedFile audio,
                                 @UiQuery("message") String typed, @UiValue UserId user) {
        return OwnedChat.answer(ownership, sessionId, user,
                session -> transcribe(session, speechToTextConfig(session), audio, typed));
    }

    private String speechToTextConfig(ManagedSession session) {
        Optional<AgentDefinition> agent = session.agent().map(SessionAgent::definition);
        return agent.map(definition -> AgentVoiceSetting.ofAgent(definition.metadata()))
                .orElseGet(AgentVoiceSetting::of)
                .speechToTextOr(CONFIG_NAME, agent.map(AgentDefinition::name).orElse(null),
                        llmConfigService::findResolvedConfig);
    }

    private UiResponse transcribe(ManagedSession session, String configName, UiUploadedFile audio, String typed) {
        SessionId chat = session.id();
        if (transcription.isEmpty()) {
            return toast(UiToast.error("This server has no speech-to-text gateway.").title("Dictation unavailable"));
        }
        if (audio.size() == 0) {
            return toast(UiToast.error("The recording was empty.").title("Nothing to transcribe"));
        }
        String filename = audio.name() == null ? "recording.webm" : audio.name();
        LlmTranscriptionResult result;
        try (InputStream recording = audio.content().open()) {
            result = transcription.get().transcribe(LlmTranscriptionGatewayRequest.of(configName,
                    recording.readAllBytes(), filename, audio.contentType()));
        } catch (Exception e) {
            log.warn("Dictation in session {} failed: {}", chat, e.toString());
            return toast(UiToast.error(reason(e, configName)).title("Dictation failed"));
        }
        String spoken = result.text() == null ? "" : result.text().strip();
        if (spoken.isEmpty()) {
            return toast(UiToast.error("The model heard nothing in the recording.").title("Nothing recognised"));
        }
        log.info("Dictated {} characters into session {}", spoken.length(), chat);
        if (runningTurnStreamRegistry.findHandle(SessionOwnership.channelOf(chat)).isPresent()) {
            return toast(UiToast.info(spoken).title("Heard while the agent was answering").sticky());
        }
        return UiResponse.patch(UiPatch.of().patch(UiPatch.Operation.replace(
                ChatMessageField.ID, composer.messageField(session).render(join(typed, spoken)))));
    }

    private static String join(String typed, String spoken) {
        if (typed == null || typed.isBlank()) return spoken;
        String head = typed.stripTrailing();
        return head.isEmpty() ? spoken : head + " " + spoken;
    }

    private static String reason(Exception e, String configName) {
        if (e instanceof DomainException) {
            return "No LLM config named '" + configName + "'. Create one of type "
                    + "Speech to text in the admin UI, or point an alias of that name at one.";
        }
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static UiResponse toast(UiToast toast) {
        return UiResponse.patch(UiPatch.of().toast(toast));
    }
}
