package ai.mindconnect.cli;

import ai.mindconnect.cli.agentclient.AgentClient;
import ai.mindconnect.jackson.JsonMapperCustomizer;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The CLI's own beans: its JSON and its client of the runtime. The runtime is the starter's. */
@Configuration
public class CliConfig {

    /** How the CLI writes JSON; the runtime the starter builds makes the mapper. */
    @Bean
    JsonMapperCustomizer jsonMapperCustomizer() {
        return mapper -> mapper
                .addModule(new JavaTimeModule())
                .enable(SerializationFeature.INDENT_OUTPUT)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @Bean
    AgentClient agentClient(PluginRegistry registry) {
        return new AgentClient(registry);
    }
}
