package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.MemoryDetailSectionComponent;
import ai.mindconnect.agent.admin.ui.component.MemoryMasterListComponent;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiSection;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Working-memory inspector: the system prompt and every windowed message as a
 * master list, the selected entry in a detail pane that row clicks replace.
 */
public final class MemoryPage extends AdminPage {

    private final SessionId sessionId;
    private final String agentName;
    private final WorkingMemory memory;
    private final MemoryMasterListComponent master;
    private final ObjectMapper json;

    /** @param agentName the agent the session runs as */
    public MemoryPage(SessionId sessionId, String agentName, WorkingMemory memory, ObjectMapper json) {
        this.sessionId = sessionId;
        this.agentName = agentName;
        this.memory = memory;
        this.json = json;
        this.master = new MemoryMasterListComponent(sessionId, memory);
    }

    @Override
    public UiPage render() {
        String sessionId = this.sessionId.value();

        UiList masterUi = master.render();
        var detail = new MemoryDetailSectionComponent(
                memory, MemoryMasterListComponent.SYS_PROMPT_SEQ, json).render();

        // The two-column grid that puts master and detail side by side is in app.css.
        var inner = UiSection.of("memory-page-" + sessionId, null)
                .section("master", null, masterUi)
                .section("detail", null, detail)
                .withCssClass("memory-page");

        UiAction compressAction = UiAction.primary("compress", "Compress").icon("collapse")
                .confirm("Compress unsummarized messages now? This summarises older "
                        + "tool results and chat turns to fit a smaller context window. "
                        + "The compressed messages stay in the conversation history.")
                .dispatch("POST", "/admin/api/sessions/" + sessionId + "/memory/compress");
        masterUi.action(compressAction);

        var section = UiSection.of("memory-session-" + sessionId,
                        "Working Memory — " + agentName + tokenUsageSuffix(memory))
                .section("memory", "Memory", inner);

        return UiPage.of("/admin/sessions/" + sessionId + "/memory", section);
    }

    /** {@link MemoryMasterListComponent#SYS_PROMPT_SEQ} selects the system prompt. */
    public UiPatch selectEntry(int seq) {
        var detail = new MemoryDetailSectionComponent(memory, seq, json);
        return patch(UiPatch.Operation.replace(MemoryDetailSectionComponent.DETAIL_ID, detail.render()));
    }

    /** " — 1,234 / 200,000 tok (0.6%)"; without the second figure for a model whose window is not known. */
    private static String tokenUsageSuffix(WorkingMemory memory) {
        int used = memory.totalTokens();
        if (memory.contextWindowTokens().isEmpty() || memory.contextWindowTokens().getAsInt() <= 0) {
            return used > 0 ? String.format("  —  %,d tok", used) : "";
        }
        int max = memory.contextWindowTokens().getAsInt();
        return String.format("  —  %,d / %,d tok (%.1f%%)", used, max, 100.0 * used / max);
    }
}
