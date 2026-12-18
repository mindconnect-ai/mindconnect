package ai.mindconnect.agent.tools.workflow.step;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.domain.StepData;
import ai.mindconnect.workflow.jackson.StepTypeRegistry;
import ai.mindconnect.workflow.jackson.WorkflowObjectMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The workflow tools' steps are stored by type id, and still read by the class names they had before. */
class StepTypeIdsTest {

    private final ObjectMapper mapper = WorkflowObjectMapperFactory.create(new JsonMapperFactory(List.of()));

    @Test
    void each_step_is_registered_under_its_own_id_and_round_trips() throws Exception {
        Map<String, StepData> steps = Map.of(
                AgentCallData.TYPE, new AgentCallData(),
                ToolCallData.TYPE, new ToolCallData(),
                SandboxCodeData.TYPE, new SandboxCodeData());
        for (Map.Entry<String, StepData> each : steps.entrySet()) {
            StepData step = each.getValue();
            step.setName("a-" + each.getKey());
            assertThat(StepTypeRegistry.current().find(each.getKey())).contains(step.getClass());
            assertThat(step.getClass().getDeclaredMethod("getType").getDeclaringClass()).isEqualTo(step.getClass());

            String json = mapper.writeValueAsString(step);

            assertThat(mapper.readTree(json).get("type").asText()).isEqualTo(each.getKey());
            assertThat(json).doesNotContain("@class");
            assertThat(mapper.writeValueAsString(mapper.readValue(json, StepData.class))).isEqualTo(json);
        }
    }

    @Test
    void a_type_key_inside_a_step_s_values_is_kept() throws Exception {
        ToolCallData call = new ToolCallData();
        call.setArgumentValues(Map.of("type", "pdf"));

        StepData read = mapper.readValue(mapper.writeValueAsString(call), StepData.class);

        assertThat(((ToolCallData) read).getArgumentValues()).isEqualTo(Map.of("type", "pdf"));
    }

    @Test
    void a_tool_call_stored_by_class_name_is_read() throws Exception {
        StepData step = mapper.readValue("""
                {"@class": "ai.mindconnect.agent.tools.workflow.step.ToolCallData", "name": "convert",
                 "tool": "document_sections", "arguments": "{}", "type": "toolcall"}""", StepData.class);

        assertThat(step).isInstanceOf(ToolCallData.class);
        assertThat(((ToolCallData) step).getTool()).isEqualTo("document_sections");
    }
}
