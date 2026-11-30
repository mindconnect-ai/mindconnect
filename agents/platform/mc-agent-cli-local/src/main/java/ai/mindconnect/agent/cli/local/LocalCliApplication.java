package ai.mindconnect.agent.cli.local;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.LocalManagementRuntimeBuilder;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * Starts the harness in the directory it is called from.
 *
 * <pre>
 * mc-local [--agent NAME] [-p PROMPT]
 * </pre>
 *
 * Without {@code -p} it converses; with it, it runs the one turn and ends.
 * The model is OpenAI's, from {@code OPENAI_API_KEY} and {@code MC_MODEL}.
 * Everything it keeps and reads of the user's lives under {@code ~/.mindconnect}
 * ({@code LocalManagementRuntimeBuilder}); writing a file or running a command asks first.
 */
public final class LocalCliApplication {

    private static final String DEFAULT_MODEL = "gpt-5-mini";

    private LocalCliApplication() {
    }

    public static void main(String[] args) {
        String agent = option(args, "--agent", LocalAgentResolver.DEFAULT_AGENT);
        String prompt = option(args, "-p", null);
        String apiKey = McEnv.get("OPENAI_API_KEY", "");
        if (apiKey.isBlank()) {
            System.err.println("OPENAI_API_KEY is not set.");
            System.exit(2);
        }
        String model = McEnv.get("MC_MODEL", DEFAULT_MODEL);
        JsonMapperFactory json = new JsonMapperFactory(List.of(new IdJsonModule(), new LlmJsonModule()));
        try (ManagementRuntime runtime = installation()
                // The model to use where no agent names one.
                .chatGateway(new OpenAiChat(apiKey, model, json).chat())
                .defaultModel(model)
                .build()) {
            Path directory = Path.of("").toAbsolutePath();
            Session session = runtime.sessionRuntime().sessionService().open(SessionSpec.of(
                    new LocalAgentResolver(runtime.agentManagement(), LocalManagementRuntimeBuilder.DEFAULT_HOME)
                            .resolve(agent, directory)).inDirectory(directory));
            LocalCli cli = new LocalCli(runtime.sessionRuntime(), session,
                    new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)), System.out);
            if (prompt == null) {
                cli.converse();
            } else {
                cli.ask(prompt);
            }
        }
    }

    /** The harness's installation, but for the model. */
    static LocalManagementRuntimeBuilder installation() {
        return new LocalManagementRuntimeBuilder()
                // What cannot be taken back by reading again asks first.
                .permissionRule(PermissionRule.ask("file_write"), PermissionRule.ask("file_edit"),
                        PermissionRule.ask("bash"));
    }

    private static String option(String[] args, String name, String otherwise) {
        for (int i = 0; i < args.length - 1; i++) {
            if (name.equals(args[i])) {
                return args[i + 1];
            }
        }
        return otherwise;
    }
}
