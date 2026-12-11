package ai.mindconnect.agent.cli;

import ai.mindconnect.agent.cli.agentclient.AgentClient;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The CLI's own beans: its JSON and its client of the runtime. The runtime is the starter's. */
@Configuration
public class CliConfig {

    /**
     * How the CLI writes JSON: indented. The runtime the starter builds makes the mapper, which writes
     * times as ISO text and reads unknown fields already.
     */
    @Bean
    JsonMapperCustomizer jsonMapperCustomizer() {
        return mapper -> mapper.enable(SerializationFeature.INDENT_OUTPUT);
    }

    @Bean
    AgentClient agentClient(PluginRegistry registry) {
        return new AgentClient(registry);
    }
}
