package ai.mindconnect.agent.management.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.format.AgentJson;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The mark of an agent stored before agents said where they came from, and from which file, stays what
 * it was: a changed mark would make every session on a stored agent read as outdated.
 */
class AgentPinDigestTest {

    private final ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create()
            .registerModule(new JavaTimeModule()).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final AgentPin pin = new AgentPin(null, null);

    @ParameterizedTest
    @CsvSource({
            "default-chat, 1316391d3b6cb6612140cd2b20b13f67e7374294d4a87505f428cba28980c0b6",
            "title-generator, 22c3538cc04a8fb16523402220391eb2392f65e65d3ecac6e2e5c346f033ab10"
    })
    void the_mark_of_a_stored_agent_is_what_it_was(String agent, String mark) throws IOException {
        ManagedAgent stored = new AgentJson(json).read(resource(agent + ".stored.json"));

        assertThat(pin.digest(stored.definition())).isEqualTo(mark);
    }

    @ParameterizedTest
    @CsvSource({"default-chat", "title-generator"})
    void where_an_agent_came_from_and_its_file_do_not_change_its_mark(String agent) throws IOException {
        AgentDefinition stored = new AgentJson(json).read(resource(agent + ".stored.json")).definition();

        assertThat(pin.digest(stored.withSource(AgentSource.PROJECT).withFile(".mindconnect/agents/x.md")))
                .isEqualTo(pin.digest(stored));
    }

    private static String resource(String name) throws IOException {
        try (InputStream in = AgentPinDigestTest.class.getResourceAsStream("/agent-files/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
