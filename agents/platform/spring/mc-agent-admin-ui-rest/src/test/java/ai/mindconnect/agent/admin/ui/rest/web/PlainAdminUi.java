package ai.mindconnect.agent.admin.ui.rest.web;

import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.ShellAdminUi;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** An admin UI that only lays out pages, with the {@link PlainAdminLayoutFactory}: what the layout advices ask of it. */
final class PlainAdminUi {

    private PlainAdminUi() {
    }

    static AdminUi withPlainLayout() {
        AdminUi adminUi = mock(AdminUi.class);
        ShellAdminUi shellAdminUi = mock(ShellAdminUi.class);
        when(adminUi.shellAdminUi()).thenReturn(shellAdminUi);
        when(shellAdminUi.adminLayoutFactory()).thenReturn(new PlainAdminLayoutFactory());
        return adminUi;
    }
}
