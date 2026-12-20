package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.domain.ImportReport;
import ai.mindconnect.agent.registry.domain.ImportedItem;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

/**
 * Registry admin UI: the result box an import leaves on the catalog and the entry page, line by
 * line.
 */
final class ImportReportComponent {

    private ImportReportComponent() {
    }

    static UiNode note(String id, String text) {
        return UiStack.of(id)
                .<UiStack>withCssClass("llm-test-result")
                .child(UiText.of(id + "-text", text).<UiText>withCssClass("llm-test-body"));
    }

    static UiNode report(String id, String headline, ImportReport report) {
        StringBuilder text = new StringBuilder(report.ok() ? "✓ " : "⚠ ");
        if (headline != null && !headline.isBlank()) {
            text.append(headline).append(" — ");
        }
        text.append(report.summary());
        for (ImportedItem item : report.items()) {
            text.append('\n').append(item);
        }
        return note(id, text.toString());
    }
}
