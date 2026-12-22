package ai.mindconnect.agent.admin.ui.rest.web;

import java.util.List;
import ai.mindconnect.agent.admin.ui.AdminLayoutFactory;
import ai.mindconnect.agent.admin.ui.AdminUiInput;
import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.agent.admin.ui.shell.AdminMenu;

/**
 * The admin layout factory for a test of what gets wrapped: it wraps as the app's does, in a layout of a signed-out
 * installation without menu contributions, branding or namespaces.
 */
final class PlainAdminLayoutFactory extends AdminLayoutFactory {

    PlainAdminLayoutFactory() {
        super(new AdminUiInput(null, null, null, null, null, null, null), null, null);
    }

    @Override
    public AdminLayout current() {
        return new AdminLayout("mc_user", false, null, null,
                new AdminMenu(false, false, false, "0.0.0", List.of()));
    }
}
