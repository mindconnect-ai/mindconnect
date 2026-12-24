package ai.mindconnect.agent.chat.ui.common;

import ai.mindconnect.agent.chat.ui.route.ChatSessionRoutes;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiHandler;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

/** Chat UI: answers a change the chat refused with a toast that says it was not applied. */
public final class NotAppliedToast implements UiFilter {

    public static UiFilter onEveryRouteButBranchingOff() {
        return UiFilter.only(route -> !route.equals(ChatSessionRoutes.FORK_AS_CHILD), new NotAppliedToast());
    }

    @Override
    public UiResponse filter(UiRequest request, UiHandler next) throws Exception {
        try {
            return next.handle(request);
        } catch (UiRequest.InvalidException unreadable) {
            throw unreadable;
        } catch (IllegalArgumentException | TurnRefusedException refused) {
            return UiResponse.patch(of(refused));
        }
    }

    public static UiPatch of(RuntimeException refused) {
        return UiPatch.of().toast(UiToast.error(refused.getMessage() == null ? "Invalid value" : refused.getMessage())
                .title("Not applied"));
    }
}
