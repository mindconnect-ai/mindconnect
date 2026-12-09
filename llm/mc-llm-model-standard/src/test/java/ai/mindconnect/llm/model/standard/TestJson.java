package ai.mindconnect.llm.model.standard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * The one mapper the tests of this module read and write JSON with, configured like a host's:
 * with the time module, as the apps register it.
 */
public final class TestJson {

    public static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());

    private TestJson() {
    }
}
