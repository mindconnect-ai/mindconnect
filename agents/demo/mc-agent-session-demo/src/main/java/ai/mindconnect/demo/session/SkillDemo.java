package ai.mindconnect.demo.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * An agent with skills from both sources: a {@code SKILL.md} file in a directory, given with
 * {@code skillDirectory(path)}, and a skill written in code, given with {@code skill(...)}. The runtime
 * lists every skill in the agent's instructions and offers the tool that loads one; the agent loads the
 * one the task needs and follows it. The demo writes the directory into a temporary folder, so the file
 * and its format are in view: a front matter with {@code name} and {@code description}, then the text.
 * How a coding harness finds skills in the user's home and the project instead: {@code
 * ProjectDirectoryDemo} of {@code mc-agent-local-demo}.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SkillDemo}
 */
public final class SkillDemo {

    private SkillDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path skills = Files.createTempDirectory("skills");
        Files.createDirectories(skills.resolve("commit-message"));
        Files.writeString(skills.resolve("commit-message/SKILL.md"), """
                ---
                name: commit-message
                description: How we write git commit messages.
                ---
                The subject says what the change makes true, in the present tense, at most 72 characters,
                no type prefix, no period. Then a blank line and one short paragraph that says why. End
                with the line `Reviewed-by-skill: commit-message`.
                """);
        AgentDefinition assistant = AgentDefinition.of("assistant", "Helps a software team.",
                "You are a helpful assistant for a software team.");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                // One from a file, one in code: to the agent they are the same.
                .skillDirectory(skills)
                .skill(SkillDefinition.of("release-notes", "How we write release notes for customers.",
                        "Group the changes under Added, Changed and Fixed, one line each, in plain words."))
                .build()) {

            Session session = runtime.openSession(assistant);
            String task = "Write a commit message for this change: the config loader used to throw a "
                    + "NullPointerException when the file had no API key line; now it falls back to the environment.";
            System.out.println("> " + task);
            Turn turn = runtime.start(session, task, SkillDemo::print);
            System.out.printf("%n[%s]%n", turn.status());
        }
    }

    private static void print(SessionEvent event) {
        switch (event.typed()) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call -> System.out.println("  calls " + call.toolName() + " " + call.arguments());
            default -> { }
        }
    }
}
