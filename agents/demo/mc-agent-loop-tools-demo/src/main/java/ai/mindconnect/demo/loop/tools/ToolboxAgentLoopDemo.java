package ai.mindconnect.demo.loop.tools;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.loop.adapter.file.DirectorySkillResolver;
import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryAgentLoop;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.adapter.tool.AgentLoopPluginToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.AskUserTool;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.gateway.LlmRuntime;

/**
 * Everything a bare loop can do, in one program: our real tools (bash, files,
 * web), a tool that waits for approval, a question to the user, skills and
 * sub-agents read from directories, and two turns on one conversation. The
 * tools, skills, agents and the agent itself are stated exactly as the session
 * demo {@code ToolboxSdkDemo} states them; only running them differs.
 *
 * <p>Runs unattended: the user's answer is the first program argument (or a
 * default), and every approval is given. Makes paid calls to OpenAI and Tavily
 * ({@code OPENAI_API_KEY}, {@code TAVILY_API_KEY} in {@code mc.env}).
 */
public final class ToolboxAgentLoopDemo {

    private static final List<String> TOOL_NAMES = List.of("bash", "file_read", "file_write", "web_search", "web_read");

    private static final List<String> QUESTIONS = List.of(
            "Find out what the latest stable Java LTS release is, write a note about it to notes.md, "
                    + "and show me the directory listing with bash.",
            "Add to the note when the next LTS release is expected, then show me the note with bash.");

    private ToolboxAgentLoopDemo() {
    }

    public static void main(String[] args) throws IOException, URISyntaxException {
        String userAnswer = args.length > 0 ? String.join(" ", args) : "the Java team";
        Path workspace = Files.createTempDirectory("toolbox-loop");

        // What there is: tools, skills, sub-agents, and the agent itself.
        ToolResolver tools = ToolResolver.firstOf(
                AgentLoopPluginToolResolver.load(workspace, Map.of("tavilyApiKey", McEnv.get("TAVILY_API_KEY", "")),
                        TOOL_NAMES::contains),
                ToolResolver.of(new AskUserTool()));
        SkillResolver skills = new DirectorySkillResolver(resource("skills"));
        AgentResolver agents = new DirectoryAgentResolver(resource("agents"));
        AgentDefinition assistant = AgentDefinition.of("assistant", "Keeps notes for the team.",
                        "You keep notes in your working directory. You have no web access yourself: hand anything on "
                                + "the web to the web-researcher. Load a skill before doing what it is for, and ask "
                                + "the user with ask_user whatever only the user knows.")
                .withTool("bash", "file_read", "file_write", "ask_user")
                .withSubAgent("web-researcher");

        try (LlmRuntime llm = OpenAi.llmRuntime()) {
            // How it runs: a loop with the model, the agent, its tools, skills and sub-agents — bash asks first.
            AgentLoop loop = InMemoryAgentLoop.builder()
                    .model(LlmChatModelGateway.of(llm.chat(), OpenAi.CONFIG))
                    .agent(assistant)
                    .toolResolver(tools)
                    .skillResolver(skills)
                    .agentResolver(agents)
                    .permissionRule(PermissionRule.ask("bash"))
                    .build();
            InMemoryTurnJournal conversation = new InMemoryTurnJournal();

            for (String question : QUESTIONS) {
                System.out.println("> " + question);
                TurnContext turn = TurnContext.of(conversation, Console::print);
                TurnOutcome outcome = loop.start(turn, TurnMessage.user(question));
                while (outcome.waitsForAnswer()) {
                    outcome = loop.resume(turn, outcome.interruption().stream()
                            .map(Console.answering(userAnswer)).toList());
                }
                System.out.printf("%n[%s]%n%n", outcome);
            }
        }
    }

    private static Path resource(String directory) throws URISyntaxException {
        return Path.of(ToolboxAgentLoopDemo.class.getResource("/" + directory).toURI());
    }
}
