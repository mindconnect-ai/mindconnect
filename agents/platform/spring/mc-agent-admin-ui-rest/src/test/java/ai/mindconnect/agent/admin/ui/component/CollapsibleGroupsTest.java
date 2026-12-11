package ai.mindconnect.agent.admin.ui.component;

import ai.mindconnect.ui.model.UiList;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CollapsibleGroupsTest {

    @Test
    void a_section_is_headed_by_its_label_and_count_under_a_summary_id_of_its_own() {
        String id = CollapsibleGroups.id("tool-group-", "Web Search");
        UiList.Item item = CollapsibleGroups.item(id, "Web Search", 3, UiList.of(id + "-list", ""));

        assertThat(id).isEqualTo("tool-group-web-search");
        assertThat(item.getId()).isEqualTo(id);
        assertThat(CollapsibleGroups.summaryId(id)).isEqualTo("tool-group-web-search-sum");
        assertThat(CollapsibleGroups.summary("Web Search", 3)).isEqualTo("Web Search  (3)");
    }

    @Test
    void capitalize_raises_the_first_letter_only() {
        assertThat(CollapsibleGroups.capitalize("workflow")).isEqualTo("Workflow");
        assertThat(CollapsibleGroups.capitalize("")).isEmpty();
        assertThat(ToolCatalogComponent.displayGroup(" ")).isEqualTo("General");
    }
}
