package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.session.domain.WorkingMemory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;

/** What the raw view shows when the record cannot be written is JSON too. */
class WorkingMemoryDetailComponentTest {

    @Test
    void aRecordThatCannotBeWrittenIsShownAsAnErrorTheViewerCanRead() throws Exception {
        ObjectMapper failing = new ObjectMapper().registerModule(new SimpleModule().addSerializer(String.class,
                new JsonSerializer<>() {
                    @Override
                    public void serialize(String value, JsonGenerator out, SerializerProvider provider)
                            throws IOException {
                        throw JsonMappingException.from(out, "cannot write \"" + value + "\"\nat all");
                    }
                }));
        var memory = new WorkingMemory("You help.", 3, Optional.of("Earlier: they said hi."), List.of(), 3,
                OptionalInt.empty());

        var detail = new WorkingMemoryDetailComponent(memory, WorkingMemoryEntryListComponent.SUMMARY_SEQ, failing).render();

        String raw = new ObjectMapper().writeValueAsString(detail);
        String shown = new ObjectMapper().readTree(raw).findValues("json").stream()
                .map(node -> node.asText()).filter(text -> text.contains("error")).findFirst().orElseThrow();
        assertThat(new ObjectMapper().readTree(shown).path("error").asText()).contains("cannot write");
    }
}
