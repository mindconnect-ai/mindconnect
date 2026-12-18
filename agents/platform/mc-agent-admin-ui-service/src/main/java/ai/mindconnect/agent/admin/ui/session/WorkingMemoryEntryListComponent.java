package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.admin.ui.route.SessionRoutes;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.ui.model.UiList;

import ai.mindconnect.agent.SessionId;

import static ai.mindconnect.agent.ui.shared.SessionTextFormat.previewOf;

/**
 * Session working-memory inspector: the master list of instructions, summary and messages, each
 * marked whether it goes to the model.
 */
final class WorkingMemoryEntryListComponent implements UiComponent {

    public static final int SYS_PROMPT_SEQ = -1;
    public static final int SUMMARY_SEQ = -2;

    private final SessionId sessionId;
    private final WorkingMemory memory;

    public WorkingMemoryEntryListComponent(SessionId sessionId, WorkingMemory memory) {
        this.sessionId = sessionId;
        this.memory = memory;
    }

    @Override
    public String id() {
        return "mem-list-" + sessionId.value();
    }

    @Override
    public UiList render() {
        var list = UiList.of(id(), "Window (" + memory.totalTokens() + " tok)");
        list.withCssClass("memory-master");

        list.item(UiList.Item.of("mem-item-sys",
                        "SYSTEM · " + memory.instructionTokens() + " tok")
                .description("System prompt")
                .dispatch("GET", itemHref(SYS_PROMPT_SEQ)));
        memory.summary().ifPresent(summary -> list.item(UiList.Item.of("mem-item-summary", "SUMMARY")
                .description(previewOf(summary))
                .dispatch("GET", itemHref(SUMMARY_SEQ))));

        for (int i = 0; i < memory.messages().size(); i++) {
            WorkingMemory.Entry entry = memory.messages().get(i);
            int seq = i + 1;
            list.item(UiList.Item.of("mem-item-" + seq, label(seq, entry))
                    .description(previewOf(entry.sentAs() != null ? entry.sentAs() : entry.message().text()))
                    .dispatch("GET", itemHref(seq)));
        }
        return list;
    }

    static String label(int seq, WorkingMemory.Entry entry) {
        return "#" + seq + " · " + entry.message().type() + " · " + entry.tokens() + " tok"
                + (entry.sentAs() != null ? " · (compressed)" : "")
                + (entry.sent() ? "" : " · (not sent)");
    }

    private String itemHref(int seq) {
        return SessionRoutes.WORKING_MEMORY.to(sessionId.value()).query("seq", seq).url();
    }
}
