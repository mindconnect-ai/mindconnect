package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import ai.mindconnect.llm.management.domain.LlmCapability;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.NamedLlmModelProvider;
import ai.mindconnect.llm.management.domain.RateLimit;
import ai.mindconnect.llm.management.domain.RetryPolicy;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/** The LLM configs of the properties: every field, a key reference, and the mistakes named by their property. */
class LlmConfigPropertyReaderTest {

    @Test
    void every_field_is_read() {
        Map<String, Object> properties = new LinkedHashMap<>();
        String luna = "mindconnect.llm.configs.luna.";
        properties.put(luna + "provider", "openai");
        properties.put(luna + "model", "gpt-6-luna");
        properties.put(luna + "base-url", "https://proxy.example.com");
        properties.put(luna + "api-key", "${OPENAI_API_KEY}");
        properties.put(luna + "type", "chat");
        properties.put(luna + "default-temperature", "0.2");
        properties.put(luna + "max-output-tokens", "8192");
        properties.put(luna + "context-window-tokens", "400000");
        properties.put(luna + "capabilities", "tool-calling, vision");
        properties.put(luna + "additional-params.reasoning_effort", "high");
        properties.put(luna + "fallback-models[0]", "claude");
        properties.put(luna + "retry.max-attempts", "5");
        properties.put(luna + "retry.base-backoff-millis", "1000");
        properties.put(luna + "rate-limit.max-concurrent-requests", "3");
        properties.put("mindconnect.llm.configs.claude.provider", "anthropic");
        properties.put("mindconnect.llm.configs.claude.model", "claude-sonnet-4-6");
        properties.put("mindconnect.llm.configs.agent-default.delegates-to", "luna");

        List<LlmConfig> configs = LlmConfigPropertyReader.read(environment(properties));

        assertThat(configs).extracting(LlmConfig::name).containsExactly("luna", "claude", "agent-default");
        LlmConfig read = configs.get(0);
        assertThat(read.provider()).isEqualTo(StandardLlmModelProvider.OPENAI);
        assertThat(read.model()).isEqualTo("gpt-6-luna");
        assertThat(read.baseUrl()).isEqualTo("https://proxy.example.com");
        assertThat(read.apiKey()).as("a reference stays a reference, for the gateway to resolve")
                .isEqualTo("${OPENAI_API_KEY}");
        assertThat(read.type()).isEqualTo(LlmConfigType.CHAT);
        assertThat(read.defaultTemperature()).isEqualTo(0.2);
        assertThat(read.maxOutputTokens()).isEqualTo(8192);
        assertThat(read.contextWindowTokens()).isEqualTo(400000);
        assertThat(read.capabilities()).containsExactly(LlmCapability.TOOL_CALLING, LlmCapability.VISION);
        assertThat(read.additionalParams()).containsExactly(Map.entry("reasoning_effort", "high"));
        assertThat(read.fallbackModels()).containsExactly("claude");
        assertThat(read.retry()).isEqualTo(new RetryPolicy(true, 5, 1000, RetryPolicy.DEFAULT_MAX_BACKOFF_MILLIS));
        assertThat(read.rateLimit()).isEqualTo(RateLimit.of(3));
        assertThat(read.isAlias()).isFalse();
        assertThat(read.version()).isNull();

        LlmConfig defaults = configs.get(1);
        assertThat(defaults.baseUrl()).isEqualTo(StandardLlmModelProvider.ANTHROPIC.defaultBaseUrl());
        assertThat(defaults.maxOutputTokens()).isEqualTo(StandardLlmModelProvider.ANTHROPIC.defaultMaxOutputTokens());
        assertThat(defaults.retry()).isNull();
        assertThat(defaults.rateLimit()).isNull();
        assertThat(defaults.capabilities()).isNull();

        LlmConfig alias = configs.get(2);
        assertThat(alias.isAlias()).isTrue();
        assertThat(alias.delegatesTo()).isEqualTo("luna");
    }

    @Test
    void a_config_keeps_its_id_from_one_start_to_the_next() {
        Map<String, Object> properties = Map.of("mindconnect.llm.configs.luna.provider", "openai",
                "mindconnect.llm.configs.luna.model", "gpt-6-luna");

        assertThat(LlmConfigPropertyReader.read(environment(properties)).get(0).id())
                .isEqualTo(LlmConfigPropertyReader.read(environment(properties)).get(0).id());
    }

    @Test
    void a_key_reference_is_not_resolved_by_spring_even_where_the_environment_has_the_variable() {
        StandardEnvironment environment = environment(Map.of("mindconnect.llm.configs.luna.provider", "openai",
                "mindconnect.llm.configs.luna.model", "gpt-6-luna",
                "mindconnect.llm.configs.luna.api-key", "${LUNA_TEST_KEY}"));
        environment.getPropertySources().addLast(new MapPropertySource("variables",
                Map.of("LUNA_TEST_KEY", "resolved-by-spring")));

        assertThat(LlmConfigPropertyReader.read(environment).get(0).apiKey()).isEqualTo("${LUNA_TEST_KEY}");
    }

    @Test
    void an_unknown_provider_is_named_by_its_property() {
        assertThatThrownBy(() -> LlmConfigPropertyReader.read(environment(Map.of(
                "mindconnect.llm.configs.luna.provider", "openia",
                "mindconnect.llm.configs.luna.model", "gpt-6-luna"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("mindconnect.llm.configs.luna.provider 'openia' is no provider")
                .hasMessageContaining("openai");
    }

    @Test
    void a_provider_of_the_application_s_own_may_be_named_beside_ours() {
        Map<String, Object> properties = Map.of(
                "mindconnect.llm.configs.echo.provider", "local-echo",
                "mindconnect.llm.configs.echo.model", "echo-1",
                "mindconnect.llm.configs.echo.base-url", "http://localhost:7777");
        NamedLlmModelProvider own = new NamedLlmModelProvider("LOCAL_ECHO");

        assertThat(LlmConfigPropertyReader.read(environment(properties), own)).singleElement()
                .extracting(LlmConfig::provider).isEqualTo(own);
        assertThatThrownBy(() -> LlmConfigPropertyReader.read(environment(properties)))
                .hasMessageStartingWith("mindconnect.llm.configs.echo.provider 'local-echo' is no provider");
    }

    @Test
    void an_assemblyai_config_needs_no_base_url_since_its_model_picks_the_host() {
        List<LlmConfig> configs = LlmConfigPropertyReader.read(environment(Map.of(
                "mindconnect.llm.configs.voice.provider", "assemblyai",
                "mindconnect.llm.configs.voice.model", "universal-3-6-pro",
                "mindconnect.llm.configs.voice.type", "speech-to-text")));

        assertThat(configs.get(0).provider()).isEqualTo(StandardLlmModelProvider.ASSEMBLYAI);
        assertThat(configs.get(0).baseUrl()).isNull();
    }

    @Test
    void a_missing_field_is_named_by_its_property() {
        assertThatThrownBy(() -> LlmConfigPropertyReader.read(environment(Map.of(
                "mindconnect.llm.configs.luna.provider", "openai"))))
                .hasMessage("mindconnect.llm.configs.luna.model is missing");
        assertThatThrownBy(() -> LlmConfigPropertyReader.read(environment(Map.of(
                "mindconnect.llm.configs.luna.model", "gpt-6-luna"))))
                .hasMessage("mindconnect.llm.configs.luna.provider is missing");
        assertThatThrownBy(() -> LlmConfigPropertyReader.read(environment(Map.of(
                "mindconnect.llm.configs.azure.provider", "azure-openai",
                "mindconnect.llm.configs.azure.model", "my-deployment"))))
                .hasMessage("mindconnect.llm.configs.azure.base-url is missing: AZURE_OPENAI has no default");
        assertThatThrownBy(() -> LlmConfigPropertyReader.read(environment(Map.of(
                "mindconnect.llm.configs.agent-default.delegates-to", "luna",
                "mindconnect.llm.configs.agent-default.model", "gpt-6-luna"))))
                .hasMessage("mindconnect.llm.configs.agent-default.delegates-to makes an alias, which sets nothing else");
    }

    @Test
    void the_default_config_is_the_one_named_else_the_only_one() {
        List<String> one = LlmConfigPropertyReader.names(environment(Map.of(
                "mindconnect.llm.configs.luna.provider", "openai",
                "mindconnect.llm.configs.luna.model", "gpt-6-luna")));

        assertThat(one).containsExactly("luna");
        assertThat(LlmConfigPropertyReader.defaultConfig(environment(Map.of()), one)).contains("luna");
        assertThat(LlmConfigPropertyReader.defaultConfig(environment(Map.of(
                "mindconnect.llm.default-config", "agent-default")), one)).contains("agent-default");
        assertThat(LlmConfigPropertyReader.defaultConfig(environment(Map.of()), List.of())).isEmpty();
        assertThat(LlmConfigPropertyReader.defaultConfig(environment(Map.of()), List.of("luna", "agent-default"))).isEmpty();
    }

    @Test
    void without_properties_there_is_no_config() {
        assertThat(LlmConfigPropertyReader.read(environment(Map.of()))).isEmpty();
        assertThat(LlmConfigPropertyReader.read(environment(Map.of("mindconnect.llm.default-config", "x"))))
                .isEmpty();
    }

    private static StandardEnvironment environment(Map<String, Object> properties) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
        return environment;
    }
}
