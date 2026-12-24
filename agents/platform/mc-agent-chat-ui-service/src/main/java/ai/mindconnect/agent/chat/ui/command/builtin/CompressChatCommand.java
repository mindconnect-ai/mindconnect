package ai.mindconnect.agent.chat.ui.command.builtin;

import ai.mindconnect.agent.chat.ui.command.ChatCommand;
import ai.mindconnect.agent.chat.ui.command.ChatCommandRequest;
import ai.mindconnect.agent.chat.ui.common.NotAppliedToast;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

/** Chat UI: {@code /compress} summarises the chat's earlier messages now, to make room in the model's context. */
public final class CompressChatCommand implements ChatCommand {

    static final String TITLE = "Working memory";

    @Override
    public String name() {
        return "/compress";
    }

    @Override
    public String description() {
        return "Summarise earlier messages to make room in the model's context";
    }

    @Override
    public UiResponse run(ChatCommandRequest request) {
        int summarisedMessageCount;
        try {
            summarisedMessageCount = request.chat().compress();
        } catch (IllegalStateException noWorkingMemory) {
            return UiResponse.patch(NotAppliedToast.of(noWorkingMemory));
        }
        String outcome = summarisedMessageCount == 0 ? "Nothing to summarise yet."
                : "Summarised " + summarisedMessageCount + " earlier messages.";
        return UiResponse.patch(UiPatch.of().toast(UiToast.success(outcome).title(TITLE)));
    }
}
