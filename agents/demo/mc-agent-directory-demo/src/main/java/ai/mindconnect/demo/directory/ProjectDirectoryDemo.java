package ai.mindconnect.demo.directory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.directory.builder.DirectorySessionRuntimeBuilder;
import ai.mindconnect.agent.plugin.skill.SkillPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * A coding agent in a session that works in a project directory, and everything the files around it
 * bring: the user's home holds a central {@code AGENTS.md} and a skill, the project its own
 * {@code AGENTS.md}, a skill under {@code .mindconnect/skills}, an agent under
 * {@code .mindconnect/agents} and a bug. The home is a temporary directory given to
 * {@code DirectorySessionRuntimeBuilder}, not {@code ~/.mindconnect}; the builder reads all of these
 * files. The instructions chain the parts together: the home's {@code AGENTS.md} wants a commit message written by its skill, the project's wants tests written by its skill and every
 * change checked by its {@code verifier} agent.
 *
 * <p>Printed by one listener of the session, which hears its sub-agent's session too
 * ({@code listen(session, …)}), each line with its agent: tools called, skills
 * loaded and sub-agents started with their origin, then the answer.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-directory-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.directory.ProjectDirectoryDemo}
 */
public final class ProjectDirectoryDemo {

    private ProjectDirectoryDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path home = Files.createTempDirectory("home");
        write(home.resolve("AGENTS.md"), """
                # The user's standing instructions
                Answer briefly. End every change with a proposed commit message, written as the
                commit-message skill says.
                """);
        write(home.resolve("skills/commit-message/SKILL.md"), """
                ---
                name: commit-message
                description: How the user writes commit messages
                ---
                A subject line in the imperative, at most 50 characters, starting with "fix:", "feat:" or
                "test:". A blank line, then one sentence on why.
                """);

        Path project = Files.createTempDirectory("project");
        write(project.resolve("AGENTS.md"), """
                # Price calculator
                Plain Java, no build tool: sources in src/, tests in test/. Write tests as the java-test
                skill says. After changing code, hand the change to the verifier agent and report its verdict.
                """);
        write(project.resolve(".mindconnect/skills/java-test/SKILL.md"), """
                ---
                name: java-test
                description: How tests are written and run in this project
                ---
                A test is a class in test/ named <Class>Test with a main method that throws an
                AssertionError on a wrong result. Run all with:
                javac -d out src/*.java test/*.java && java -cp out <Class>Test
                """);
        write(project.resolve(".mindconnect/agents/verifier.md"), """
                ---
                name: verifier
                description: Checks that a change compiles and its tests pass
                tools: bash, file_read
                ---
                You verify. Compile the sources and run the tests as the project's AGENTS.md says, then
                answer PASS or FAIL with what you ran.
                """);
        write(project.resolve("src/PriceCalculator.java"), """
                public final class PriceCalculator {
                    /** The price after a discount of percent per cent. */
                    public static double discounted(double price, int percent) {
                        return price * (1 - percent / 100);
                    }
                }
                """);

        AgentDefinition coder = AgentDefinition.builder()
                .name("coder")
                .description("Changes code in the working directory.")
                .instructions("You are a coding agent. Follow the instructions of the user and of the project, and load "
                        + "a skill before doing what it is for.")
                .model("gpt-6-luna")
                .tools("bash", "file_read", "file_write", "file_edit", "file_list", "grep", "glob")
                .build();

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .home(home)
                // Commands and file changes ask unless allowed; this project is a temporary directory.
                .permissionRule(PermissionRule.allow("bash"), PermissionRule.allow("file_write"),
                        PermissionRule.allow("file_edit"))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(coder).inDirectory(project));

            Map<SessionId, String> agentBySession = new ConcurrentHashMap<>(Map.of(session.id(), coder.name()));
            try (Subscription subscription = runtime.sessionService().listen(session.id(), new SessionListener() {
                @Override
                public void event(TurnEvent event) {
                    event.as(SkillPlugin.SKILL_LOADED).ifPresent(skill -> System.out.printf("[%s loaded skill] %s from %s%n",
                            agentBySession.get(event.sessionId()), skill.name(), skill.origin()));
                    switch (event.event()) {
                        case SessionStreamEvent.SubAgentStarted started -> {
                            agentBySession.put(event.sessionId(), started.agentName());
                            System.out.printf("[sub-agent started] %s from %s%n", started.agentName(),
                                    started.origin().orElse("the runtime"));
                        }
                        case TurnStreamEvent.ToolCallStarted call ->
                                System.out.printf("  %s calls %s%n", agentBySession.get(event.sessionId()), call.toolName());
                        default -> { }
                    }
                }

                @Override
                public void session(SessionLifecycleEvent event) {
                    // Opened, renamed, status changed: what a list of sessions would show, not this demo.
                }
            })) {
                String task = "A 25 % discount on 80 should give 60, but PriceCalculator gives 80. Fix it, add a "
                        + "test and propose a commit message.";
                System.out.println("> " + task);
                Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), task));
                System.out.printf("%n%s%n[%s]%n", turn.text(), turn.status());
            }
        }
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
