package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.ui.model.UiNode;

/**
 * How full the context window is: a compact bar plus a readout, for the
 * conversation header's extra slot.
 */
public final class TokenUsageComponent implements UiComponent {

    private final String idPrefix;
    private final WorkingMemory memory;

    public TokenUsageComponent(String idPrefix, WorkingMemory memory) {
        this.idPrefix = idPrefix;
        this.memory = memory;
    }

    @Override
    public String id() {
        return idPrefix + ":tok";
    }

    @Override
    public UiNode render() {
        return tokenUsageBar(memory);
    }

    public String suffix() {
        return tokenUsageSuffix(memory);
    }

    private ai.mindconnect.ui.model.UiNode tokenUsageBar(WorkingMemory memory) {
        if (memory == null) return null;
        int used = memory.totalTokens();
        int max = memory.contextWindowTokens().orElse(0);
        var label = ai.mindconnect.ui.model.UiText
                .of(idPrefix + ":tok-label", tokenUsageSuffix(memory).replace("  —  ", ""))
                .withCssClass("chat-token-text");
        if (max <= 0) {
            return used > 0 ? label : null;
        }
        double pct = 100.0 * used / max;
        var bar = ai.mindconnect.ui.model.UiProgress.of(used, max).showValue(false);
        bar.setId(idPrefix + ":tok-bar");
        if (pct >= 90) bar.status(ai.mindconnect.ui.model.UiProgress.Status.ERROR);
        else if (pct >= 75) bar.status(ai.mindconnect.ui.model.UiProgress.Status.WARNING);
        var wrap = ai.mindconnect.ui.model.UiStack.of(id());
        wrap.direction(ai.mindconnect.ui.model.UiStack.Direction.HORIZONTAL);
        wrap.gap(8);
        wrap.withCssClass("chat-token-usage");
        wrap.child(bar).child(label);
        return wrap;
    }

    private String tokenUsageSuffix(WorkingMemory memory) {
        if (memory == null) return "";
        int used = memory.totalTokens();
        int max = memory.contextWindowTokens().orElse(0);
        if (max <= 0) {
            return used > 0 ? String.format("  —  %,d tok", used) : "";
        }
        double pct = 100.0 * used / max;
        return String.format("  —  %,d / %,d tok (%.1f%%)", used, max, pct);
    }}
