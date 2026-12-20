package ai.mindconnect.agent.cli;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.cli.agentclient.AgentClient;
import ai.mindconnect.agent.cli.mcp.McpProjectServerLoader;
import ai.mindconnect.agent.cli.mcp.McpServerListRenderer;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.session.directory.SettingsFilePlugin;
import ai.mindconnect.agent.starter.session.ManagementRuntimeBuilderCustomizer;
import ai.mindconnect.agent.tool.service.UserToolPolicy;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.nio.file.Path;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

/** The CLI's own beans: its JSON, the home's files and MCP servers, its client of the runtime and its seeding. The runtime is the starter's. */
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
        Path directory = home(home);
        return builder -> builder.instructionFiles(directory)
                .skillDirectory(directory.resolve("skills"))
                .settingsFiles(directory)
                .agentDirectory(directory.resolve("agents"));
    }

    /**
     * The one user of the CLI is the admin of their own machine: they may add any tool to their
     * sessions, the tools of the MCP servers they name in {@code mcp.json} among them, where a server's
     * users may add only tools that read.
     */
    @Bean
    Plugin userAddsAnyTool() {
        return Plugin.of("cli-user-adds-any-tool", registry -> registry.provide(UserToolPolicy.class, () -> toolName -> true));
    }

    @Bean
    McpProjectServerLoader mcpProjectServerLoader(PluginRegistry registry, @Value("${MC_HOME:}") String home,
                                                  @Value("${mindconnect.user.id}") String userId) {
        return McpProjectServerLoader.inHome(registry, home(home), UserId.of(userId));
    }

    /**
     * Before the CLI talks: the servers of the home's {@code mcp.json} are its sessions' tools from the
     * first turn on, and each turn brings those of its session's project with it.
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    ApplicationRunner mcpServersOfTheFile(McpProjectServerLoader loader, PluginRegistry registry) {
        return arguments -> loader.install(registry, line -> System.out.println("\033[90m[" + line + "]\033[0m"));
    }

    @Bean
    SlashCommand mcpCommand(PluginRegistry registry, McpProjectServerLoader projectLoader) {
        McpServerListRenderer renderer = new McpServerListRenderer(registry);
        return SlashCommand.of("/mcp", "list the MCP servers and their tools; /mcp trust uses the project's mcp.json",
                (session, argument) -> argument.equals("trust")
                        ? projectLoader.trust(session.directories().workingDirectory()) : renderer.render());
    }

    /** The user's prompt files live in the home, beside the skills and agents kept there. */
    @Bean
    SlashCommandCatalog slashCommandCatalog(List<SlashCommand> commands, @Value("${MC_HOME:}") String home) {
        return new SlashCommandCatalog(commands, new PromptFileReader(home(home).resolve("commands")));
    }

    @Bean
    SlashCommand modelCommand(PluginRegistry registry) {
        return new ModelCommand(registry);
    }

    /** {@code MC_HOME}, else {@code ~/.mindconnect}, as {@code mc} has it. */
    private static Path home(String mcHome) {
        return mcHome == null || mcHome.isBlank() ? SettingsFilePlugin.DEFAULT_HOME : Path.of(mcHome);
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
