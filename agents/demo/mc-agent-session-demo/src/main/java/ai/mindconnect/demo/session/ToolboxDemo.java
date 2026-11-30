package ai.mindconnect.demo.session;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.service.AskUserTool;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.tools.web.WebSearchToolFactory;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * Everything at once, in a session: the shipped tools (bash, files, web), the tools that change things
 * (bash, file_write) only after approval, a question to the user, a skill and a sub-agent read from
 * directories ({@code src/main/resources}), and two turns in one session. The agent takes its share of
 * the tools by naming them. It runs unattended: every approval is given, and the user's answer is
 * fixed. The skill and the sub-agent are found with {@code Path.of(getResource(...).toURI())}, which
 * works on the class path of {@code target/classes} as the run command below uses it, not inside a
 * packed jar; {@code SkillDemo} and {@code SubAgentDemo} write their files into a temporary directory
 * instead.
 *
 * <p>Run with {@code OPENAI_API_KEY} and {@code TAVILY_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.ToolboxDemo}
 */
public final class ToolboxDemo {

    private ToolboxDemo() {
    }

    public static void main(String[] args) throws IOException, URISyntaxException {
        Path workspace = Files.createTempDirectory("toolbox-demo");
        AgentDefinition assistant = AgentDefinition.of("assistant", "Keeps notes for the team.",
                        "You keep notes in your working directory. You have no web access yourself: hand anything on "
                                + "the web to the web-researcher. Load a skill before doing what it is for, and ask "
                                + "the user with ask_user whatever only the user knows.")
                .withTool("bash", "file_read", "file_write", "ask_user")
                .withSubAgents(List.of("web-researcher"));

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .tools(BuiltInTools.in(workspace))
                .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
                .tool(new AskUserTool())
                .skillDirectory(resource("skills"))
                .agentDirectory(resource("agents"))
                .permissionRule(PermissionRule.ask("bash"))
                .build()) {
            Session session = runtime.openSession(assistant);

            for (String question : List.of(
                    "In which year was Java 1.0 released? Write a note about it to notes.md and show the file with bash.",
                    "Add to the note who created Java, then show the note with bash.")) {
                System.out.println("> " + question);
                Turn turn = runtime.start(session, question, ToolboxDemo::print);
                while (turn.waitsForAnswer()) {
                    turn = runtime.resume(turn, turn.interruptions().stream().map(ToolboxDemo::answer).toList(),
                            ToolboxDemo::print);
                }
                System.out.printf("%n[%s]%n%n", turn.status());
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

    private static void print(SessionEvent event) {
        switch (event.typed()) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call -> System.out.println("  calls " + call.toolName());
            default -> { }
        }
    }

    private static Path resource(String directory) throws URISyntaxException {
        return Path.of(ToolboxDemo.class.getResource("/" + directory).toURI());
    }
}
