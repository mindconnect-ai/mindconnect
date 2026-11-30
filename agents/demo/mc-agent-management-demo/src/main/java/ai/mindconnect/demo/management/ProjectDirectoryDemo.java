package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.directory.DirectoryPromptPlugin;
import ai.mindconnect.agent.management.directory.ProjectAgentPlugin;
import ai.mindconnect.agent.management.directory.SkillSourcePlugin;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * A coding agent in a session that works in a project directory, and everything the files around it
 * bring: the user's home holds a central {@code AGENTS.md} and a skill, the project its own
 * {@code AGENTS.md}, a skill under {@code .mindconnect/skills}, an agent under
 * {@code .mindconnect/agents} and a bug. The home is a temporary directory given by settings, not
 * {@code ~/.mindconnect}. The instructions chain the parts together: the home's {@code AGENTS.md}
 * wants a commit message written by its skill, the project's wants tests written by its skill and every
 * change checked by its {@code verifier} agent.
 *
 * <p>Printed from the events of the session and its sub-agent's ({@code stream(session, true, ...)}):
 * each skill loaded, with where it came from, each sub-agent called, then the answer.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.ProjectDirectoryDemo}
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
                skill says. Before you answer, hand the change to the verifier agent and report its verdict.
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

        AgentDefinition coder = AgentDefinition.of("coder", "Changes code in the working directory.",
                        "You are a coding agent. Follow the instructions of the user and of the project, and load "
                                + "a skill before doing what it is for.")
                .withTool("bash", "file_read", "file_write", "file_edit", "file_list", "grep", "glob")
                // Workaround: sub-agent tools are offered only to an agent that names a sub-agent, so the
                // project's agent must be known by name here, although the project brings it.
                .withSubAgent("verifier");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                // Workaround: the built-in tools in the builder do not read the session's working
                // directory, so the project is given here as well as to the session below.
                .tools(BuiltInTools.in(project))
                // AGENTS.md of the home and of the working directory, in the system prompt.
                .plugin(new DirectoryPromptPlugin())
                .setting(DirectoryPromptPlugin.USER_INSTRUCTIONS, home.toString())
                // Skills of the home and of the working directory's .mindconnect/skills.
                .plugin(new SkillSourcePlugin())
                .setting(SkillSourcePlugin.USER_SKILLS, home.resolve("skills").toString())
                // Agents of the working directory's .mindconnect/agents, as sub-agents.
                .plugin(new ProjectAgentPlugin())
                .build()) {
            // Workaround: no openSession(agent, workingDirectory); the directory is session metadata
            // under a key of the management API.
            Session session = runtime.sessionService().open(new SessionSpec(SessionSpec.LOCAL_USER, null, coder,
                    Map.of(ManagedSession.WORKING_DIRECTORY, project.toString())));

            Map<String, String> skillByCall = new ConcurrentHashMap<>();
            try (Subscription events = runtime.sessionService().stream(session.id(), true, event -> {
                switch (event.typed()) {
                    case TurnStreamEvent.ToolCallStarted call when call.toolName().equals("skill") ->
                            skillByCall.put(call.callId(), String.valueOf(call.arguments().get("name")));
                    // Workaround: no event says where a skill came from; its result names its directory.
                    case TurnStreamEvent.ToolCallResult result when skillByCall.containsKey(result.callId()) ->
                            System.out.printf("[skill loaded] %s from %s%n", skillByCall.get(result.callId()),
                                    result.result().contains(project.toString()) ? "the project"
                                            : result.result().contains(home.toString()) ? "the home" : "elsewhere");
                    // Workaround: the event does not say where the agent came from; its session's agent does.
                    case SessionStreamEvent.SubAgentStarted started ->
                            System.out.printf("[sub-agent called] %s from %s%n", started.agentName(),
                                    runtime.resumeSession(event.sessionId()).agent().metadata()
                                            .getOrDefault(SubAgentToolResolver.ORIGIN, "the runtime"));
                    case TurnStreamEvent.ToolCallStarted call -> System.out.println("  calls " + call.toolName());
                    default -> { }
                }
            })) {
                String task = "A 25 % discount on 80 should give 60, but PriceCalculator gives 80. Fix it, add a "
                        + "test and propose a commit message.";
                System.out.println("> " + task);
                Turn turn = runtime.start(session, task);
                System.out.printf("%n%s%n[%s]%n", turn.outcome().text(), turn.status());
            }
        }
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
