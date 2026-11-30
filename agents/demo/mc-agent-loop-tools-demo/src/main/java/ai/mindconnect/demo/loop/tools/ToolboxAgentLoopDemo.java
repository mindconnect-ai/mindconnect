package ai.mindconnect.demo.loop.tools;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.service.AskUserTool;
import ai.mindconnect.agent.tools.web.WebSearchToolFactory;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * Everything a bare loop can do, in one program: the shipped tools (bash, files, web), the tools that
 * change things (bash, file_write) only after approval, a question to the user, a skill and a sub-agent
 * read from directories ({@code src/main/resources}), and two turns on one conversation. The agent takes
 * its share of the tools by naming them. It runs unattended: every approval is given, and the user's
 * answer is fixed. The session level states the same with {@code SessionRuntimeBuilder}: {@code ToolboxDemo}.
 *
 * <p>Run with {@code OPENAI_API_KEY} and {@code TAVILY_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-loop-tools-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.tools.ToolboxAgentLoopDemo}
 */
public final class ToolboxAgentLoopDemo {

    private ToolboxAgentLoopDemo() {
    }

    public static void main(String[] args) throws IOException, URISyntaxException {
        Path workspace = Files.createTempDirectory("toolbox-loop-demo");
        AgentDefinition assistant = AgentDefinition.of("assistant", "Keeps notes for the team.",
                        "You keep notes in your working directory. You have no web access yourself: hand anything on "
                                + "the web to the web-researcher. Load a skill before doing what it is for, and ask "
                                + "the user with ask_user whatever only the user knows.")
                .withTool("bash", "file_read", "file_write", "ask_user")
                .withSubAgents(List.of("web-researcher"));

        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .agent(assistant)
                .tools(BuiltInTools.in(workspace))
                .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
                .tool(new AskUserTool())
                .skillDirectory(resource("skills"))
                .agentDirectory(resource("agents"))
                .permissionRule(PermissionRule.ask("bash"))
                .build()) {
            InMemoryTurnJournal conversation = new InMemoryTurnJournal();

            for (String question : List.of(
                    "In which year was Java 1.0 released? Write a note about it to notes.md and show the file with bash.",
                    "Add to the note who created Java, then show the note with bash.")) {
                System.out.println("> " + question);
                TurnContext turn = TurnContext.of(conversation, ToolboxAgentLoopDemo::print);
                TurnOutcome outcome = loop.start(turn, TurnMessage.user(question));
                while (outcome.waitsForAnswer()) {
                    outcome = loop.resume(turn, outcome.interruptions().stream().map(ToolboxAgentLoopDemo::answer).toList());
                }
                System.out.printf("%n[%s]%n%n", outcome);
            }
        }
    }

    /** Every approval is given; a question to the user gets the same answer. */
    private static InterruptionAnswer answer(Interruption waiting) {
        if (Interruption.TOOL_APPROVAL.equals(waiting.kind())) {
            System.out.println("Allow " + waiting.call().toolName() + " " + waiting.call().arguments() + "? yes");
            return InterruptionAnswer.approve(waiting.id());
        }
        System.out.println("? " + waiting.question().orElseThrow() + " the Java team");
        return InterruptionAnswer.text(waiting.id(), "the Java team");
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call -> System.out.println("  calls " + call.toolName());
            default -> { }
        }
    }

    private static Path resource(String directory) throws URISyntaxException {
        return Path.of(ToolboxAgentLoopDemo.class.getResource("/" + directory).toURI());
    }
}
