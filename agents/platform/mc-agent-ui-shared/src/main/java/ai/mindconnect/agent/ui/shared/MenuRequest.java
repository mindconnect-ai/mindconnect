package ai.mindconnect.agent.ui.shared;

import java.util.Optional;

import ai.mindconnect.agent.UserId;

/** Whom a host's menu is drawn for: the user, if one is signed in, and whether they shape the namespace. */
public record MenuRequest(Optional<UserId> user, boolean admin) {

    public MenuRequest {
        user = user == null ? Optional.empty() : user;
    }
}
