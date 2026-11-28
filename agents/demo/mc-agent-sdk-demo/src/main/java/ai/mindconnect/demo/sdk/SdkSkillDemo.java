package ai.mindconnect.demo.sdk;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.runtime.api.domain.Turn;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionSpec;
import ai.mindconnect.agent.sdk.AgentRuntime;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;

/**
 * An agent with skills, through the SDK: {@code skill(...)} hands the builder a
 * skill, and the skill capability, which the SDK installs anyway, lists it in the
 * agent's instructions and gives it {@code load_skill}. The agent loads the one
 * a task needs and follows it.
 *
 * <p>Makes paid calls to OpenAI; the key comes from {@code OPENAI_API_KEY} in the
 * environment or the repository's {@code mc.env}.
 */
public final class SdkSkillDemo {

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

    private SdkSkillDemo() {
    }

    public static void main(String[] args) {
        AgentDefinition assistant = new AgentDefinition("assistant", "Writes what developers need.",
                "You are a helpful assistant for a software team.",
                ModelSettings.ofModel("openai-mini"), List.of(), 10, Map.of());
        try (LlmRuntime llm = LlmRuntime.builder()
                     .gatewayProvider(LlmStandardProviders.create())
                     .configRepository(InMemoryLlmConfigRepository.of(
                             LlmConfig.openAi("openai-mini", "gpt-5.4-mini", McEnv.get("OPENAI_API_KEY", ""))))
                     .build();
             AgentRuntime runtime = AgentRuntime.builder()
                     .model(llm.chat())
                     .agent(assistant)
                     .skill(COMMIT_MESSAGE)
                     .skill(RELEASE_NOTES)
                     .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("demo"), assistant));
            String question = args.length > 0 ? String.join(" ", args) : DEFAULT_TASK;
            System.out.println("> " + question);
            Turn turn = runtime.start(session, question, Console::print);
            System.out.printf("%n[%s]%n", turn.status());
        }
    }
}
