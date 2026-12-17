package ai.mindconnect.agent.cli;

import ai.mindconnect.agent.cli.agentclient.AgentClient;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The CLI's own beans: its JSON, its client of the runtime and its seeding. The runtime is the starter's. */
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

    @Bean
    InitialDataLoader initialDataLoader(LocalManagementRuntime runtime) {
        ObjectMapper objectMapper = runtime.get(ObjectMapper.class);
        return new InitialDataLoader(runtime.get(LlmConfigRepository.class), runtime.agentManagement(),
                runtime.get(SkillRepository.class), objectMapper);
    }
}
