package ai.mindconnect.agent.admin.ui.component;

import ai.mindconnect.agent.admin.ui.view.UsageText;
import ai.mindconnect.llm.management.domain.LlmCostText;
import ai.mindconnect.agent.admin.service.SessionCost;
import ai.mindconnect.agent.session.domain.SessionUsage.ModelUsage;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.ui.model.UiColumn;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiSection;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a session — or all sessions of an agent — used and cost: the tokens and the cost in all,
 * and below, folded away, one row per config, model and day with its tokens and cost. The rows
 * are where a price is looked up, so they are also where an "unknown" cost is explained.
 */
public final class SessionUsageComponent implements UiComponent {

    private final String id;
    private final String title;
    private final SessionCost cost;

    /** @param title what was counted, for the heading */
    public SessionUsageComponent(String id, String title, SessionCost cost) {
        this.id = id;
        this.title = title;
        this.cost = cost;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public UiNode render() {
        UiStack stack = UiStack.of(id).gap(8);
        stack.child(UiDetail.of(id + "-summary", title).icon("coins")
                .field(UiField.text("tokens", "Tokens", UsageText.tokens(cost.usage().total())))
                .field(UiField.text("cost", "Cost", LlmCostText.of(cost.cost()))));
        List<ModelUsage> byModel = cost.usage().byModel();
        if (!byModel.isEmpty()) {
            stack.child(UiSection.of(id + "-by-model", null)
                    .section(id + "-by-model-body", null, byModelTable())
                    .collapsible("Per model (" + byModel.size() + ")", false));
        }
        return stack;
    }

    private UiTable byModelTable() {
        UiTable table = UiTable.of(id + "-by-model-table", null).stackOnMobile(true)
                .column(UiColumn.text("config", "Config"))
                .column(UiColumn.text("model", "Model"))
                .column(UiColumn.text("day", "Day (UTC)"))
                .column(UiColumn.number("input", "In"))
                .column(UiColumn.number("cached", "Cached"))
                .column(UiColumn.number("output", "Out"))
                .column(UiColumn.number("reasoning", "Reasoning"))
                .column(UiColumn.text("cost", "Cost"));
        List<ModelUsage> byModel = cost.usage().byModel();
        for (int i = 0; i < byModel.size(); i++) {
            ModelUsage entry = byModel.get(i);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(i));
            row.put("config", entry.llmConfigName() == null ? "" : entry.llmConfigName());
            row.put("model", entry.modelName() == null ? "" : entry.modelName());
            row.put("day", entry.day() == null ? "" : entry.day().toString());
            row.put("input", entry.usage().inputTokens());
            row.put("cached", entry.usage().cachedInputTokens());
            row.put("output", entry.usage().outputTokens());
            row.put("reasoning", entry.usage().reasoningTokens());
            row.put("cost", LlmCostText.cell(cost.costByModel().get(i)));
            table.row(row);
        }
        return table;
    }
}
