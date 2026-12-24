package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.session.CallerSessionAccess;
import ai.mindconnect.agent.api.service.usage.SessionCostService;
import ai.mindconnect.agent.admin.ui.session.SessionFileUiService;
import ai.mindconnect.agent.admin.ui.session.SessionTraceUiService;
import ai.mindconnect.agent.admin.ui.session.SessionUiService;
import ai.mindconnect.agent.admin.ui.session.SessionUsageUiService;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.Facade;
import ai.mindconnect.llm.management.port.in.LlmCostService;

import java.util.List;

/** Admin UI, sessions part: a session's working memory and todos, its traces, its usage and its files. */
@Facade
public final class SessionAdminUi {

    static final List<Class<?>> REQUIRED_SERVICES = List.of(SessionService.class, LlmCostService.class, UserHome.class);

    private final SessionUiService sessionUiService;
    private final SessionTraceUiService sessionTraceUiService;
    private final SessionUsageUiService sessionUsageUiService;
    private final SessionFileUiService sessionFileUiService;

    public SessionAdminUi(AdminUiInput input, CallerSessionAccess callerSessionAccess, SessionOwnership ownership) {
        LocalManagementRuntime runtime = input.runtime();
        SessionCostService sessionCostService = new SessionCostService(runtime.get(SessionService.class),
                runtime.get(LlmCostService.class));

        this.sessionUiService = new SessionUiService(runtime, callerSessionAccess);
        this.sessionTraceUiService = new SessionTraceUiService(runtime, sessionCostService, callerSessionAccess);
        this.sessionUsageUiService = new SessionUsageUiService(runtime, sessionCostService, callerSessionAccess);
        this.sessionFileUiService = new SessionFileUiService(ownership, runtime.get(UserHome.class), runtime);
    }

    public List<Object> endpoints() {
        return List.of(sessionUiService, sessionTraceUiService, sessionUsageUiService, sessionFileUiService);
    }

    public SessionUiService sessionUiService() {
        return sessionUiService;
    }

    public SessionTraceUiService sessionTraceUiService() {
        return sessionTraceUiService;
    }

    public SessionUsageUiService sessionUsageUiService() {
        return sessionUsageUiService;
    }

    public SessionFileUiService sessionFileUiService() {
        return sessionFileUiService;
    }
}
