package ai.mindconnect.agent.admin.ui.common;

import ai.mindconnect.agent.admin.ui.tool.ToolCatalogComponent;
import ai.mindconnect.ui.model.UiList;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CollapsibleGroupTest {

    @Test
    void a_section_is_headed_by_its_label_and_count_under_a_summary_id_of_its_own() {
        String id = CollapsibleGroup.id("tool-group-", "Web Search");
        UiList.Item item = CollapsibleGroup.item(id, "Web Search", 3, UiList.of(id + "-list", ""));

        assertThat(id).isEqualTo("tool-group-web-search");
        assertThat(item.getId()).isEqualTo(id);
        assertThat(CollapsibleGroup.summaryId(id)).isEqualTo("tool-group-web-search-sum");
        assertThat(CollapsibleGroup.summary("Web Search", 3)).isEqualTo("Web Search  (3)");
    }

    @Test
    void capitalize_raises_the_first_letter_only() {
        assertThat(CollapsibleGroup.capitalize("workflow")).isEqualTo("Workflow");
        assertThat(CollapsibleGroup.capitalize("")).isEmpty();
        assertThat(ToolCatalogComponent.displayGroup(" ")).isEqualTo("General");
    }
}
