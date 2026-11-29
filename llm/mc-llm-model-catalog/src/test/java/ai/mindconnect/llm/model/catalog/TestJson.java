package ai.mindconnect.llm.model.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;

/** The one mapper the tests of this module read provider listings with. */
public final class TestJson {

    public static final ObjectMapper MAPPER = new ObjectMapper();

    private TestJson() {
    }
}
