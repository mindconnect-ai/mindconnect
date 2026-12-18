package ai.mindconnect.agent.chat.ui.common;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

import java.util.function.Function;

/**
 * Chat UI: answers a call about one chat with what it shows — from the chat as stored, or from the chat opened for the
 * caller where its turns are worked on — or not found when the chat is not the caller's.
 */
public final class OwnedChat {

    private OwnedChat() {
    }

    public static UiResponse answer(SessionOwnership ownership, String sessionId, UserId user,
                                    Function<ManagedSession, UiResponse> answer) {
        return ownership.findForWriting(SessionId.of(sessionId), user).map(answer).orElseGet(UiResponse::notFound);
    }

    public static UiResponse opened(SessionOwnership ownership, String sessionId, UserId user,
                                    Function<ManagedSessionHandle, UiResponse> answer) {
        return ownership.openForWriting(SessionId.of(sessionId), user).map(answer).orElseGet(UiResponse::notFound);
    }

    public static UiResponse patch(SessionOwnership ownership, String sessionId, UserId user,
                                   Function<ManagedSession, UiPatch> answer) {
        return ownership.findForWriting(SessionId.of(sessionId), user)
                .map(session -> UiResponse.patch(answer.apply(session)))
                .orElseGet(UiResponse::notFound);
    }

    public static UiResponse patchOpened(SessionOwnership ownership, String sessionId, UserId user,
                                         Function<ManagedSessionHandle, UiPatch> answer) {
        return ownership.openForWriting(SessionId.of(sessionId), user)
                .map(session -> UiResponse.patch(answer.apply(session)))
                .orElseGet(UiResponse::notFound);
    }

    public static UiResponse page(SessionOwnership ownership, String sessionId, UserId user,
                                  Function<ManagedSession, UiPage> answer) {
        return ownership.findForWriting(SessionId.of(sessionId), user)
                .map(session -> UiResponse.page(answer.apply(session)))
                .orElseGet(UiResponse::notFound);
    }
}
