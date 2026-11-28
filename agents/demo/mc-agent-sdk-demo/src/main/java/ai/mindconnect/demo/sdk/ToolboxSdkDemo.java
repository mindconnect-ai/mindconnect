package ai.mindconnect.demo.sdk;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.loop.adapter.file.DirectorySkillResolver;
import ai.mindconnect.agent.loop.adapter.tool.AgentLoopPluginToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.AskUserTool;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionSpec;
import ai.mindconnect.agent.runtime.api.domain.Turn;
import ai.mindconnect.agent.sdk.AgentRuntime;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.gateway.LlmRuntime;

/**
 * The toolbox of {@code ToolboxAgentLoopDemo}, in a session: the same tools —
 * bash asks first —, the same skills and sub-agents from the same kind of
 * directories, the same agent, stated the same way. What the session adds:
 * the runtime keeps the conversation, each sub-agent runs as a turn in a
 * session of its own, and the agent names the sub-agents it may call.
 *
 * <p>Runs unattended: the user's answer is the first program argument (or a
 * default), and every approval is given. Makes paid calls to OpenAI and Tavily
 * ({@code OPENAI_API_KEY}, {@code TAVILY_API_KEY} in {@code mc.env}).
 */
public final class ToolboxSdkDemo {

    private static final List<String> TOOL_NAMES = List.of("bash", "file_read", "file_write", "web_search", "web_read");

    private static final List<String> QUESTIONS = List.of(
            "Find out what the latest stable Java LTS release is, write a note about it to notes.md, "
                    + "and show me the directory listing with bash.",
            "Add to the note when the next LTS release is expected, then show me the note with bash.");

    private ToolboxSdkDemo() {
    }

    public static void main(String[] args) throws IOException, URISyntaxException {
        String userAnswer = args.length > 0 ? String.join(" ", args) : "the Java team";
        Path workspace = Files.createTempDirectory("toolbox-sdk");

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

        try (LlmRuntime llm = OpenAi.llmRuntime();
             // How it runs: a runtime with the model, the tools, skills and sub-agents — bash asks first.
             AgentRuntime runtime = AgentRuntime.builder()
                     .model(llm.chat(), OpenAi.CONFIG)
                     .toolResolver(tools)
                     .skillResolver(skills)
                     .agentResolver(agents)
                     .permissionRule(PermissionRule.ask("bash"))
                     .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("demo"), assistant));

            for (String question : QUESTIONS) {
                System.out.println("> " + question);
                Turn turn = runtime.start(session, question, Console::print);
                while (turn.waitsForAnswer()) {
                    turn = runtime.resume(turn, Console::print, turn.interruption().stream()
                            .map(Console.answering(userAnswer)).toList());
                }
                System.out.printf("%n[%s]%n%n", turn.status());
            }
        }
    }

    private static Path resource(String directory) throws URISyntaxException {
        return Path.of(ToolboxSdkDemo.class.getResource("/" + directory).toURI());
    }
}
