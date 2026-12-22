package ai.mindconnect.agent.ui.shared;

import java.util.Objects;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Scope;

/** Who opened a page's live stream, and the scope the request that opened it worked in. */
public record LiveRequest(UserId user, Scope scope) {

    public LiveRequest {
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(scope, "scope");
    }
}
