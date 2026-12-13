package ai.mindconnect.agent.admin.ui.initialdata;

import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.EntityType;
import ai.mindconnect.agent.management.initialdata.FieldChange;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.InitialDataUpdate;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.Status;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the routes the initial data update list dispatches to: the per-item Apply, the
 * per-field Apply on every diff row (the client fills {@code {id}} with the
 * row id, which is the field name), and Apply all.
 */
class InitialDataUpdateListActionUrlsTest {

    private static InitialDataUpdate changed() {
        return new InitialDataUpdate(EntityType.LLM_CONFIG, "default", Status.CHANGED, List.of(
                new FieldChange("model", "old-model", "new-model"),
                new FieldChange("apiKey", "my-real-secret", "bundled-placeholder-key")));
    }

    private static String renderedJson(InitialDataUpdate... pending) throws Exception {
        return new ObjectMapper()
                .writeValueAsString(new InitialDataUpdateListComponent(List.of(pending)).render());
    }

    @Test
    void everyDiffRowCarriesItsOwnApply() throws Exception {
        String json = renderedJson(changed());

        assertThat(json).contains(
                "\"url\":\"/admin/initial-data-updates/apply-field?id=llm-config%3Adefault&field={id}\"");
        // The row id is what {id} becomes — the field name.
        assertThat(json).contains("\"id\":\"model\"");
        assertThat(json).contains("\"id\":\"apiKey\"");
    }

    @Test
    void wholeRecordAndApplyAllKeepTheirRoutes() throws Exception {
        String json = renderedJson(changed());

        assertThat(json).contains("\"url\":\"/admin/initial-data-updates/apply?id=llm-config%3Adefault\"");
        assertThat(json).contains("\"url\":\"/admin/initial-data-updates/apply-all\"");
    }

    @Test
    void aNewRecordHasNoDiffTableAndSoNoPerFieldApply() throws Exception {
        String json = renderedJson(
                new InitialDataUpdate(EntityType.AGENT, "Scout", Status.NEW, List.of()));

        assertThat(json).doesNotContain("apply-field");
        assertThat(json).contains("\"url\":\"/admin/initial-data-updates/apply?id=agent%3AScout\"");
    }
}
