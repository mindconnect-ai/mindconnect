package ai.mindconnect.demo.session;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.tool.AskUserTool;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.tools.web.WebSearchToolFactory;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;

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
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Keeps notes for the team.")
                .instructions("You keep notes in your working directory. You have no web access yourself: hand anything on "
                        + "the web to the web-researcher. Load a skill before doing what it is for, and ask "
                        + "the user with ask_user whatever only the user knows.")
                .model("gpt-6-luna")
                .tools("bash", "file_read", "file_write", "ask_user")
                .subAgents("web-researcher")
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .builtInTools(BuiltInTools.in(workspace))
                .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
                .tool(new AskUserTool())
                .skillDirectory(resource("skills"))
                .agentDirectory(resource("agents"))
                .permissionRule(PermissionRule.ask("bash"))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(assistant));

            for (String question : List.of(
                    "In which year was Java 1.0 released? Write a note about it to notes.md and show the file with bash.",
                    "Add to the note who created Java, then show the note with bash.")) {
                System.out.println("> " + question);
                CompletableFuture<Turn> over = new CompletableFuture<>();
                runtime.turnService().submit(TurnRequest.text(session.id(), question), new TurnListener() {
                    @Override
                    public void event(TurnEvent event) {
                        print(event);
                    }

                    @Override
                    public void delta(TurnDelta delta) {
                        if (delta.kind() == TurnDelta.Kind.TEXT) {
                            System.out.print(delta.text());
                        }
                    }

                    // Told after everything the turn said up to its stop; the answers set it going again.
                    @Override
                    public void waiting(Turn turn) {
                        runtime.turnService().submitResume(turn.id(), turn.interruptions().stream().map(ToolboxDemo::answer)
                                .toList());
                    }

                    @Override
                    public void ended(Turn turn) {
                        over.complete(turn);
                    }
                });
                System.out.printf("%n[%s]%n%n", over.join().status());
            }
        }
    }

    /** Every approval is given; a question to the user gets the same answer. */
    private static InterruptionAnswer answer(Interruption waiting) {
        Optional<ToolCall> approval = waiting.toolApproval();
        if (approval.isPresent()) {
            System.out.println("Allow " + approval.get().toolName() + " " + waiting.runsWith() + "? yes");
            return InterruptionAnswer.approve(waiting.id());
        }
        System.out.println("? " + waiting.question().orElseThrow() + " the Java team");
        return InterruptionAnswer.text(waiting.id(), "the Java team");
    }

    private static void print(TurnEvent event) {
        switch (event.event()) {
            case TurnStreamEvent.ToolCallStarted call -> System.out.println("  calls " + call.toolName());
            default -> { }
        }
    }

    private static Path resource(String directory) throws URISyntaxException {
        return Path.of(ToolboxDemo.class.getResource("/" + directory).toURI());
    }
}
