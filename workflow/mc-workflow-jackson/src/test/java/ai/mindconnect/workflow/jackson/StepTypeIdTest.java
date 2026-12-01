package ai.mindconnect.workflow.jackson;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.domain.AssignVariablesData;
import ai.mindconnect.workflow.domain.CodeData;
import ai.mindconnect.workflow.domain.ForEachData;
import ai.mindconnect.workflow.domain.IfData;
import ai.mindconnect.workflow.domain.StepData;
import ai.mindconnect.workflow.domain.WorkflowData;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Steps stored by type id, and the class names they were stored under before. */
class StepTypeIdTest {

    private final ObjectMapper mapper = WorkflowObjectMapperFactory.create(new JsonMapperFactory(List.of()));
    private final StepTypeRegistry registry = StepTypeRegistry.current();

    private String write(Object value) throws Exception {
        return mapper.writeValueAsString(value);
    }

    private JsonNode tree(String json) throws Exception {
        return mapper.readTree(json);
    }

    private WorkflowData stored(String resource) throws Exception {
        try (InputStream in = getClass().getResourceAsStream(resource)) {
            return mapper.readValue(in, WorkflowData.class);
        }
    }

    @Test
    void every_step_type_round_trips_under_its_id_written_first() throws Exception {
        assertThat(registry.ids()).contains("workflow", "block", "foreach", "if", "halt", "jumpto",
                "assignvariables", "callworkflow", "code", "httpcall", "uppercase");
        for (String id : registry.ids()) {
            StepData step = registry.find(id).orElseThrow().getDeclaredConstructor().newInstance();
            step.setName("a-" + id);

            String json = write(step);

            assertThat(tree(json).fieldNames().next()).as(id).isEqualTo("type");
            assertThat(tree(json).get("type").asText()).as(id).isEqualTo(id);
            assertThat(json).as(id).doesNotContain("@class").doesNotContain("ai.mindconnect");
            StepData read = mapper.readValue(json, StepData.class);
            assertThat(read).as(id).isInstanceOf(step.getClass());
            assertThat(write(read)).as(id).isEqualTo(json);
        }
    }

    @Test
    void each_built_in_step_declares_its_id_so_a_class_rename_keeps_it() throws Exception {
        for (String id : registry.ids()) {
            Class<? extends StepData> type = registry.find(id).orElseThrow();
            assertThat(type.getDeclaredMethod("getType").getDeclaringClass()).as(id).isEqualTo(type);
        }
    }

    @Test
    void the_class_names_stored_before_name_the_same_ids() {
        for (Map.Entry<String, String> stored : StepTypeRegistry.STORED_CLASS_NAMES.entrySet()) {
            registry.find(stored.getValue()).ifPresent(type ->
                    assertThat(type.getName()).as(stored.getValue()).isEqualTo(stored.getKey()));
        }
        assertThat(StepTypeRegistry.STORED_CLASS_NAMES.values()).containsAll(
                registry.ids().stream().filter(id -> !id.equals(UppercaseData.TYPE)).toList());
    }

    @Test
    void a_workflow_stored_with_class_names_loads_and_is_written_by_type_id() throws Exception {
        WorkflowData workflow = stored("/stored-before-type-ids/classify-numbers.json");

        assertThat(workflow.getSteps()).hasSize(2);
        assertThat(workflow.getSteps().get(0)).isInstanceOf(AssignVariablesData.class);
        ForEachData loop = (ForEachData) workflow.getSteps().get(1);
        IfData check = (IfData) loop.getSteps().get(0);
        assertThat(check.getConditions()[0].getThenBlock().getSteps().get(0)).isInstanceOf(CodeData.class);
        assertThat(check.getElseBlock().getName()).isEqualTo("small-branch");

        String json = write(workflow);
        assertThat(json).doesNotContain("@class");
        assertThat(tree(json).at("/steps/1/steps/0/conditions/0/thenBlock/type").asText()).isEqualTo("block");
        assertThat(mapper.readValue(json, WorkflowData.class)).isEqualTo(workflow);
    }

    @Test
    void a_step_stored_with_a_class_name_and_no_type_loads() throws Exception {
        WorkflowData workflow = stored("/stored-before-type-ids/wf_hello.json");

        assertThat(workflow.getSteps().get(0)).isInstanceOf(AssignVariablesData.class);
    }

    @Test
    void a_stored_class_name_wins_over_the_type_an_old_file_only_showed() throws Exception {
        String json = "{\"@class\": \"ai.mindconnect.workflow.domain.CodeData\", \"type\": \"halt\", \"name\": \"c\"}";

        assertThat(mapper.readValue(json, StepData.class)).isInstanceOf(CodeData.class);
    }

    @Test
    void a_step_type_a_plugin_registers_is_stored_under_its_id() throws Exception {
        UppercaseData step = new UppercaseData();
        step.setText("owl");

        String json = write(step);

        assertThat(tree(json).get("type").asText()).isEqualTo("uppercase");
        assertThat(mapper.readValue(json, StepData.class)).isEqualTo(step);
        assertThat(mapper.readValue("{\"@class\": \"" + UppercaseData.class.getName() + "\", \"text\": \"owl\"}",
                StepData.class)).isEqualTo(step);
    }

    @Test
    void a_step_type_that_is_not_registered_is_stored_under_its_class_name() throws Exception {
        UnlistedData step = new UnlistedData();
        step.setText("owl");

        String json = write(step);

        assertThat(tree(json).get("type").asText()).isEqualTo(UnlistedData.class.getName());
        assertThat(mapper.readValue(json, StepData.class)).isEqualTo(step);
        assertThat(mapper.readValue("{\"@class\": \"" + UnlistedData.class.getName() + "\", \"type\": \"unlisted\"}",
                StepData.class)).isInstanceOf(UnlistedData.class);
    }

    @Test
    void an_unknown_type_id_is_named_with_the_known_ones() {
        assertThatThrownBy(() -> mapper.readValue("{\"type\": \"nosuchstep\", \"name\": \"x\"}", StepData.class))
                .hasMessageContaining("'nosuchstep'")
                .hasMessageContaining("known type ids = [")
                .hasMessageContaining("foreach")
                .hasMessageContaining("uppercase");
    }

    @Test
    void a_class_that_is_not_a_step_is_not_a_step_type() {
        assertThatThrownBy(() -> mapper.readValue("{\"type\": \"java.lang.String\"}", StepData.class))
                .hasMessageContaining("'java.lang.String'")
                .hasMessageContaining("known type ids");
    }

    @Test
    void a_step_without_a_type_says_where_the_type_goes() {
        assertThatThrownBy(() -> mapper.readValue("{\"name\": \"x\"}", StepData.class))
                .hasMessageContaining("\"type\"")
                .hasMessageContaining("known type ids");
    }
}
