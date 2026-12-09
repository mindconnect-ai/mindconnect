package ai.mindconnect.agent.command;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.cli.AgentCliApplication;
import ai.mindconnect.cli.agentclient.AgentClient;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The {@code mc} command and the Spring CLI work on one data directory: a session opened in one is
 * listed and continued in the other, both ways. Each runs as its own "process" — the Spring CLI's
 * context closed before {@code mc} is called, since a data directory is one process's at a time —
 * with the CLI's own defaults ({@code MC_HOME}, the user {@code local}, the task queue on files) and a
 * model the test speaks for.
 */
@Timeout(120)
class SharedDataDirectoryTest {

    private static final AgentDefinition HELPER = AgentDefinition.builder()
            .name("helper")
            .description("Helps.")
            .instructions("You help.")
            .model("any")
            .maxRounds(5)
            .build();

    @TempDir
    Path home;
    @TempDir
    Path project;

    private final ScriptedModel model = new ScriptedModel().alwaysAnswer("A title");

    @Test
    void a_session_of_either_is_listed_and_continued_in_the_other() throws Exception {
        String fromSpring;
        try (ConfigurableApplicationContext cli = springCli()) {
            AgentClient client = cli.getBean(AgentClient.class);
            ManagedAgent helper = cli.getBean(PluginRegistry.class).get(AgentManagement.class).create(ManagedAgent.of(HELPER));
            ManagedSession session = client.startSession(helper.id(), SessionSpec.LOCAL_USER, project.toString());
            fromSpring = session.id().value();
            model.answer("Spring answers.");
            client.submit(session.id(), "Hello from the Spring CLI.", turn -> { }, shown -> { });
            assertThat(turns(cli).awaitIdle(session.id(), Duration.ofSeconds(30))).isNotEqualTo(SessionStatus.BUSY);
        }

        JsonNode listed = mc("--json", "session", "list").json();
        assertThat(listed.get("sessions")).extracting(each -> each.get("id").asText()).contains(fromSpring);
        model.answer("mc answers.");
        assertThat(mc("ask", fromSpring, "Hello from mc.").exitCode()).isZero();
        String fromMc = mc("session", "open", "--agent", "helper").out().strip();
        model.answer("mc answers again.");
        assertThat(mc("ask", fromMc, "A session of mc.").exitCode()).isZero();

        try (ConfigurableApplicationContext cli = springCli()) {
            AgentClient client = cli.getBean(AgentClient.class);
            ManagedAgent helper = client.listAgents().stream()
                    .filter(agent -> agent.definition().name().equals("helper")).findFirst().orElseThrow();
            assertThat(client.listSessions(helper.id(), SessionSpec.LOCAL_USER))
                    .extracting(session -> session.id().value()).contains(fromSpring, fromMc);
            assertThat(texts(client.loadHistory(ai.mindconnect.agent.SessionId.of(fromSpring))))
                    .containsSubsequence("Hello from the Spring CLI.", "Spring answers.", "Hello from mc.", "mc answers.");

            model.answer("Spring goes on.");
            var mcSession = ai.mindconnect.agent.SessionId.of(fromMc);
            client.submit(mcSession, "On in the Spring CLI.", turn -> { }, shown -> { });
            assertThat(turns(cli).awaitIdle(mcSession, Duration.ofSeconds(30))).isNotEqualTo(SessionStatus.BUSY);
            assertThat(texts(client.loadHistory(mcSession)))
                    .containsSubsequence("A session of mc.", "mc answers again.", "On in the Spring CLI.", "Spring goes on.");
        }
    }

    /** The Spring CLI's context over the home, without its REPL, on the test's model. */
    private ConfigurableApplicationContext springCli() {
        return new SpringApplicationBuilder(AgentCliApplication.class)
                .initializers(context -> {
                    context.addBeanFactoryPostProcessor(factory ->
                            ((BeanDefinitionRegistry) factory).removeBeanDefinition("cliRunner"));
                    ((GenericApplicationContext) context).registerBean("scriptedModel", Plugin.class,
                            () -> Plugin.of("scripted-model", into -> into.provide(ModelGateway.class, () -> model)));
                })
                .properties("MC_HOME=" + home, "mindconnect.tools.base-dir=" + project)
                .run();
    }

    private static TurnService turns(ConfigurableApplicationContext cli) {
        return cli.getBean(PluginRegistry.class).get(TurnService.class);
    }

    private static List<String> texts(List<ManagedMessage> messages) {
        return messages.stream().map(message -> message.message().text()).toList();
    }

    /** One call of {@code mc}, as its own process would make it, over the same home. */
    private CommandRunnerOutcome mc(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        String[] call = new String[args.length + 2];
        call[0] = "--home";
        call[1] = home.toString();
        System.arraycopy(args, 0, call, 2, args.length);
        int exitCode = new CommandLine((builder, any, turn) -> {
                    builder.modelGateway(model);
                    return "scripted";
                }, Map.of(), project,
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8))
                .run(call);
        return new CommandRunnerOutcome(exitCode, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private record CommandRunnerOutcome(int exitCode, String out, String err) {

        JsonNode json() throws Exception {
            return new ObjectMapper().readTree(out);
        }
    }
}
