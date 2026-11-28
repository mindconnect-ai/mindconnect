package ai.mindconnect.demo.runtime;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.capabilities.domain.SkillDefinition;
import ai.mindconnect.agent.capabilities.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.runtime.api.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.ModelSettings;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionSpec;
import ai.mindconnect.agent.runtime.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.runtime.capabilities.skill.SessionSkillResolver;
import ai.mindconnect.agent.runtime.capabilities.skill.SkillPlugin;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * An agent with skills, through the runtime's API: the skill capability lists
 * the skills in the agent's instructions and gives it the tool that loads one; the
 * agent loads the one a task needs and follows it. The skills here come from a
 * list in code; a program could read them from {@code .mc/skills} folders or a
 * store instead, through a {@link SkillResolver} of its own — the same port a
 * bare loop reads its skills from.
 *
 * <p>Makes paid calls to OpenAI ({@code OPENAI_API_KEY}).
 */
public final class SkillRuntimeDemo {

    private static final SkillDefinition COMMIT_MESSAGE = SkillDefinition.of("commit-message",
            "How we write git commit messages.",
            """
            Write the commit message in our house style:
            - The subject says what the change makes true, in the present tense, as a sentence about
              the code ("The parser keeps blank lines"), at most 72 characters, no type prefix, no period.
            - Leave one blank line, then a body of one or two short paragraphs that says why.
            - Never write "fix", "update" or "refactor" in the subject.
            """);

    private static final SkillDefinition RELEASE_NOTES = SkillDefinition.of("release-notes",
            "How we write release notes for customers.",
            "Group the changes under Added, Changed and Fixed, one line each, in plain words for customers.");

    private static final String DEFAULT_TASK = "Write a commit message for this change: the config loader used to "
            + "throw a NullPointerException when mc.env had no OPENAI_API_KEY line; now it falls back to the "
            + "environment variable.";

    private SkillRuntimeDemo() {
    }

    public static void main(String[] args) {
        AgentDefinition assistant = new AgentDefinition("assistant", "Writes what developers need.",
                "You are a helpful assistant for a software team.",
                ModelSettings.ofModel(OpenAi.CONFIG), List.of(), 10, Map.of());
        SkillResolver skills = SkillResolver.of(COMMIT_MESSAGE, RELEASE_NOTES);

        try (LlmRuntime llm = OpenAi.llmRuntime();
             LocalAgentRuntime runtime = new LocalAgentRuntime(llm.chat(),
                     SessionToolResolver.of(ToolResolver.of(List.of())), List.of(),
                     List.of(new SkillPlugin(), contributing(skills)))) {
            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("demo"), assistant));
            TurnConsole.ask(runtime, session, args.length > 0 ? String.join(" ", args) : DEFAULT_TASK);
        }
    }

    /** The skills as a plugin the runtime installs, beside the skill capability that reads them. */
    private static Plugin contributing(SkillResolver skills) {
        return new Plugin() {
            @Override
            public String name() {
                return "demo-skills";
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.contribute(SessionSkillResolver.class, SessionSkillResolver.of(skills));
            }
        };
    }
}
