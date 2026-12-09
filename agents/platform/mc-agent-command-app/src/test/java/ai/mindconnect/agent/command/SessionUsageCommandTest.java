package ai.mindconnect.agent.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.command.CommandRunner.Outcome;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.domain.LlmPrice;

/** {@code mc session show} says what a session's model calls used and, at the home's prices, cost. */
@Timeout(60)
class SessionUsageCommandTest {

    @TempDir
    Path home;
    @TempDir
    Path project;

    private final ScriptedModel model = new ScriptedModel().usage(1_000_000, 100_000);

    private CommandRunner mc() {
        return new CommandRunner(home, project, (builder, any, turn) -> {
            builder.modelGateway(model);
            return "scripted";
        });
    }

    @BeforeEach
    void agents_on_two_models_and_a_price_for_one() throws IOException {
        Files.createDirectories(home.resolve("agents"));
        Files.writeString(home.resolve("agents/priced.md"), "---\nmodel: fast\n---\nYou help cheaply.");
        Files.writeString(home.resolve("agents/unpriced.md"), "---\nmodel: strong\n---\nYou help dearly.");
        Files.createDirectories(home.resolve(ConfiguredPrice.PRICE_DIRECTORY));
        LlmPrice price = LlmPrice.of("fast", "fast", LocalDate.parse("2026-01-01"))
                .inputPerMillion(new BigDecimal("0.25")).outputPerMillion(new BigDecimal("2")).build();
        new JsonMapperFactory(List.of(new LlmJsonModule(), new JavaTimeModule())).create()
                .writeValue(home.resolve(ConfiguredPrice.PRICE_DIRECTORY).resolve("fast.json").toFile(), price);
    }

    @Test
    void a_session_shows_its_usage_and_what_it_cost_at_the_homes_price() {
        String session = mc().open("--agent", "priced");
        model.answer("Cheap.");
        mc().run("ask", session, "Hi.");

        Outcome shown = mc().run("session", "show", session);
        JsonNode json = mc().run("--json", "session", "show", session).json();

        assertThat(shown.out()).contains("usage: 1000000 input, 100000 output tokens", "cost: 0.4500 USD");
        assertThat(json.get("session").get("id").asText()).isEqualTo(session);
        assertThat(json.get("usage").get("usage").get("inputTokens").asLong()).isEqualTo(1_000_000);
        assertThat(json.get("usage").get("usageIncludingChildSessions").get("outputTokens").asLong()).isEqualTo(100_000);
        assertThat(json.get("usage").get("cost").get("USD").decimalValue()).isEqualByComparingTo("0.45");
        assertThat(json.get("usage").get("unpriced")).isEmpty();
    }

    @Test
    void the_usage_of_a_model_without_a_price_is_shown_as_unpriced() {
        String session = mc().open("--agent", "unpriced");
        model.answer("Dear.");
        mc().run("ask", session, "Hi.");

        Outcome shown = mc().run("session", "show", session);
        JsonNode json = mc().run("--json", "session", "show", session).json();

        assertThat(shown.out()).contains("cost: unknown (no price for strong/strong on ");
        assertThat(json.get("usage").get("cost")).isEmpty();
        assertThat(json.get("usage").get("unpriced").get(0).get("llmConfigName").asText()).isEqualTo("strong");
    }
}
