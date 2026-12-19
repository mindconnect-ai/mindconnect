package ai.mindconnect.agent.cli;

import ai.mindconnect.agent.cli.agentclient.AgentClient;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.session.directory.SettingsFilePlugin;
import ai.mindconnect.agent.starter.session.ManagementRuntimeBuilderCustomizer;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The CLI's own beans: its JSON, the home's files, its client of the runtime and its seeding. The runtime is the starter's. */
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

    /**
     * The files around a session in the user's home, read as the {@code mc} command reads them: the
     * {@code AGENTS.md}, the {@code settings.json}, the skills in {@code skills/} and the agents in
     * {@code agents/}. The starter reads a project's files already and keeps the data below the same
     * home; without this the home's files would be looked for in the data directory's user homes.
     */
    @Bean
    ManagementRuntimeBuilderCustomizer homeFiles(@Value("${MC_HOME:}") String home) {
        Path directory = home == null || home.isBlank() ? SettingsFilePlugin.DEFAULT_HOME : Path.of(home);
        return builder -> builder.instructionFiles(directory)
                .skillDirectory(directory.resolve("skills"))
                .settingsFiles(directory)
                .agentDirectory(directory.resolve("agents"));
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
