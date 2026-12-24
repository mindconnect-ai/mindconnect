package ai.mindconnect.agent.chat.ui.dictation;

import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.component.ChatMessageField;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.ui.endpoint.UiUploadedFile;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Dictation transcribes with the speech-to-text config the chat's agent names, and with the one named
 * like the transcription API's default where the agent names none, or one that does not exist.
 */
class DictationSpeechConfigTest {

    private static final SessionId CHAT = SessionId.of("chat-1");
    private static final UserId ANN = UserId.of("ann");

    private final List<String> transcribedWith = new CopyOnWriteArrayList<>();

    @Test
    void the_agents_speech_to_text_config_transcribes() {
        dictate(Map.of("voice", Map.of("speechToText", "agent-stt")));

        assertThat(transcribedWith).containsExactly("agent-stt");
    }

    @Test
    void an_agent_that_names_none_dictates_with_the_default() {
        dictate(Map.of("voice", Map.of("textToSpeech", "agent-tts")));

        assertThat(transcribedWith).containsExactly(DictationUiService.CONFIG_NAME);
    }

    @Test
    void a_config_the_agent_names_that_does_not_exist_is_the_default() {
        dictate(Map.of("voice", Map.of("speechToText", "deleted-stt")));

        assertThat(transcribedWith).containsExactly(DictationUiService.CONFIG_NAME);
    }

    private void dictate(Map<String, Object> metadata) {
        AgentDefinition agent = AgentDefinition.of("scout", "model").withMetadata(metadata);
        ManagedSession chat = new ManagedSession(CHAT, ANN, Optional.empty(),
                Optional.of(new SessionAgent(agent, false, Optional.empty())), Optional.empty(), ManagedSession.CHAT,
                SessionStatus.IDLE, SessionDirectories.NONE, Instant.EPOCH, Map.of());
        SessionOwnership ownership = mock(SessionOwnership.class);
        when(ownership.findForWriting(CHAT, ANN)).thenReturn(Optional.of(chat));
        LlmConfigService configs = mock(LlmConfigService.class);
        when(configs.findResolvedConfig(anyString())).thenReturn(Optional.empty());
        when(configs.findResolvedConfig("agent-stt")).thenReturn(Optional.of(LlmConfig.alias("agent-stt", "whisper")));
        LlmTranscriptionGateway transcription = request -> {
            transcribedWith.add(request.configName());
            return LlmTranscriptionResult.of("Hallo");
        };
        ChatComposer composer = mock(ChatComposer.class);
        when(composer.messageField(any())).thenReturn(new ChatMessageField(List.of()));
        var dictation = new DictationUiService(Optional.of(transcription), ownership,
                new RunningTurnStreamRegistry(), configs, composer);

        dictation.transcribe(CHAT.value(), new UiUploadedFile("audio", "speech.webm", "audio/webm", 3,
                () -> new ByteArrayInputStream(new byte[]{1, 2, 3})), null, ANN);
    }
}
