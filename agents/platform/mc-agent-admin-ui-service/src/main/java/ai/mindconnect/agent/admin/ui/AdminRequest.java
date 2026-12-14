package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.UserId;

import java.util.Optional;

/**
 * Admin UI: what the host reads off the request being answered: the host in the address bar (null outside a
 * request), the base URL the application is reached under, and who signed in, by id and by the name to show.
 */
public interface AdminRequest {

    String addressBarHostOrNull();

    String baseUrl();

    Optional<UserId> signedInUser();

    String signedInUserName();
}
