package ai.mindconnect.agent.starter.scripted;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;

/**
 * Offers the provider {@code scripted} to the application, as a provider of its own: the session
 * starter lets a config of the properties name it and routes its calls to {@link ScriptedChatModel}.
 * Off unless {@code mindconnect.llm.scripted.enabled} is {@code true}, and said loudly when on: a
 * server answering from scripts must never pass for one that asks a model.
 */
@AutoConfiguration
@ConditionalOnProperty(name = "mindconnect.llm.scripted.enabled", havingValue = "true")
public class ScriptedModelAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(ScriptedModelAutoConfiguration.class);

    @Bean
    LlmModelProvider scriptedModelProvider() {
        return ScriptedModelProvider.SCRIPTED;
    }

    /**
     * A mapper of its own, for the arguments a script writes as JSON: the runtime's mapper is made by the
     * runtime that this bundle is part of, so asking for it here would make the runtime wait for itself.
     */
    @Bean(destroyMethod = "")
    LlmModelBundle scriptedModelBundle() {
        log.warn("The scripted model is switched on (mindconnect.llm.scripted.enabled): a config with provider "
                + "'scripted' answers from the script in the user message, and no model is asked");
        ScriptedChatModel model = new ScriptedChatModel(new JsonMapperFactory(List.of()).create());
        return () -> Map.of(ScriptedModelProvider.SCRIPTED.providerId(), model);
    }
}
