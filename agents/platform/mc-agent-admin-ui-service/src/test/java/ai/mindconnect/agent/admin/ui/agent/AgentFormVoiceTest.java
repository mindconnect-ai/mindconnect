package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiFieldGroup;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The agent form's Voice section offers the speech-to-text and text-to-speech configs, aliases that lead
 * to one included, after "Default", and the greeting; it saves the two names and the greeting into the
 * agent's voice map and keeps the map's other entries, and a name whose config is gone stays chosen.
 */
class AgentFormVoiceTest {

    private final DefaultLlmConfigService configs = configs();

    private static DefaultLlmConfigService configs() {
        InMemoryLlmConfigRepository repository = new InMemoryLlmConfigRepository(TenantScope.local());
        repository.save(LlmConfig.of("chat", StandardLlmModelProvider.OPENAI, "gpt-4o"));
        repository.save(LlmConfig.of("whisper", StandardLlmModelProvider.OPENAI, "whisper-1")
                .withType(LlmConfigType.SPEECH_TO_TEXT));
        repository.save(LlmConfig.alias("speech-to-text", "whisper"));
        repository.save(LlmConfig.of("nova", StandardLlmModelProvider.OPENAI, "gpt-4o-mini-tts")
                .withType(LlmConfigType.TEXT_TO_SPEECH));
        return new DefaultLlmConfigService(repository, new InMemoryLlmPriceRepository(TenantScope.local()));
    }

    private static ManagedAgent agent(Map<String, Object> voice) {
        AgentDefinition definition = AgentDefinition.of("scout", "chat");
        if (voice != null) definition = definition.withMetadata("voice", voice);
        return new ManagedAgent(AgentId.random(), definition, Optional.empty(), Optional.empty(), Optional.empty(),
                ManagedAgent.Status.ACTIVE, Optional.empty(), Optional.empty(), 0);
    }

    private UiNode rendered(ManagedAgent agent) {
        return new AgentFormComponent(agent, configs, null, List.of(), new ObjectMapper(), null).render();
    }

    private UiField field(ManagedAgent agent, String id) {
        UiForm form = ((UiStack) rendered(agent)).getChildren().stream()
                .filter(UiForm.class::isInstance).map(UiForm.class::cast).findFirst().orElseThrow();
        UiFieldGroup voice = form.getContent().stream().filter(UiFieldGroup.class::isInstance)
                .map(UiFieldGroup.class::cast).filter(group -> "Voice".equals(group.getTitle())).findFirst().orElseThrow();
        return voice.getContent().stream().map(UiField.class::cast).filter(f -> id.equals(f.getId()))
                .findFirst().orElseThrow();
    }

    private static List<String> values(UiField field) {
        return field.getOptions().stream().map(UiField.Option::getValue).toList();
    }

    private ManagedAgent saved(ManagedAgent agent, Map<String, Object> changes) {
        Map<String, Object> body = new HashMap<>(Map.of("name", "scout", "llmConfigName", "chat",
                "speechToText", String.valueOf(field(agent, "speechToText").getValue()),
                "textToSpeech", String.valueOf(field(agent, "textToSpeech").getValue()),
                "greeting", String.valueOf(field(agent, "greeting").getValue())));
        body.putAll(changes);
        return new AgentFormReader(new ObjectMapper()).edit(rendered(agent), new FormBody(body)).apply(agent);
    }

    @Test
    void the_selects_offer_default_and_the_configs_of_their_type() {
        ManagedAgent agent = agent(null);

        assertThat(values(field(agent, "speechToText"))).containsExactly("", "speech-to-text", "whisper");
        assertThat(field(agent, "speechToText").getOptions().getFirst().getLabel()).isEqualTo("Default");
        assertThat(values(field(agent, "textToSpeech"))).containsExactly("", "nova");
        assertThat(field(agent, "speechToText").getValue()).isEqualTo("");
    }

    @Test
    void saving_both_names_keeps_the_other_entries_of_the_voice_map() {
        ManagedAgent agent = agent(Map.of("answerQuestionByVoice", Map.of("enabled", true)));

        ManagedAgent changed = saved(agent, Map.of("speechToText", "whisper", "textToSpeech", "nova"));

        assertThat(changed.definition().metadata().get("voice")).isEqualTo(Map.of(
                "answerQuestionByVoice", Map.of("enabled", true), "speechToText", "whisper", "textToSpeech", "nova"));
    }

    @Test
    void back_to_default_takes_the_name_out() {
        ManagedAgent agent = agent(Map.of("speechToText", "whisper", "phraseAfterSilence", Map.of("enabled", false)));

        ManagedAgent changed = saved(agent, Map.of("speechToText", ""));

        assertThat(changed.definition().metadata().get("voice")).isEqualTo(Map.of(
                "phraseAfterSilence", Map.of("enabled", false)));
    }

    @Test
    void a_name_whose_config_is_gone_is_shown_as_missing_and_kept_on_save() {
        ManagedAgent agent = agent(Map.of("textToSpeech", "deleted-tts"));

        UiField textToSpeech = field(agent, "textToSpeech");
        assertThat(textToSpeech.getValue()).isEqualTo("deleted-tts");
        assertThat(textToSpeech.getOptions().getLast().getLabel()).isEqualTo("deleted-tts (missing)");

        ManagedAgent changed = saved(agent, Map.of("speechToText", "whisper"));

        assertThat(changed.definition().metadata().get("voice")).isEqualTo(Map.of(
                "speechToText", "whisper", "textToSpeech", "deleted-tts"));
    }

    @Test
    void the_greeting_is_shown_and_saved_beside_the_other_entries_of_the_voice_map() {
        ManagedAgent agent = agent(Map.of("textToSpeech", "nova", "greeting", "Hallo!",
                "phraseAfterSilence", Map.of("enabled", false)));

        assertThat(field(agent, "greeting").getValue()).isEqualTo("Hallo!");
        assertThat(field(agent(null), "greeting").getValue()).isEqualTo("");

        ManagedAgent changed = saved(agent, Map.of("greeting", "Guten Tag, hier ist Ida."));

        assertThat(changed.definition().metadata().get("voice")).isEqualTo(Map.of("textToSpeech", "nova",
                "greeting", "Guten Tag, hier ist Ida.", "phraseAfterSilence", Map.of("enabled", false)));
    }

    @Test
    void an_emptied_greeting_is_taken_out() {
        ManagedAgent agent = agent(Map.of("greeting", "Hallo!", "phraseAfterSilence", Map.of("enabled", false)));

        ManagedAgent changed = saved(agent, Map.of("greeting", ""));

        assertThat(changed.definition().metadata().get("voice")).isEqualTo(Map.of(
                "phraseAfterSilence", Map.of("enabled", false)));
    }
}
