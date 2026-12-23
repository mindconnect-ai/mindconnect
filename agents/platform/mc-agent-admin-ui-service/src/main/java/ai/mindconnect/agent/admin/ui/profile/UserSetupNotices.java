package ai.mindconnect.agent.admin.ui.profile;

import java.util.Objects;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.credentials.port.in.ConnectionService;

/**
 * Admin UI setup: brings a user's "still to connect" notices up to date, each pointing at the profile page. The
 * host calls it once per signed-in session.
 */
public final class UserSetupNotices {

    /** The session attribute a host notes the check under. */
    public static final String CHECKED_SESSION_ATTRIBUTE = "mindconnect.setup.checked";

    private final ManagementRuntime runtime;

    public UserSetupNotices(ManagementRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    public void update(UserId user) {
        runtime.find(ConnectionService.class)
                .ifPresent(service -> service.updateSetupNotices(user, AdminLayout.PROFILE_URL));
    }
}
