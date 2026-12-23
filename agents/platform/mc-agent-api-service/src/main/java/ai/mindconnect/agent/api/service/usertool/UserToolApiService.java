package ai.mindconnect.agent.api.service.usertool;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.agent.tool.service.UserToolCatalogue;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolChange;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * The tools a caller added to their own chats, beside those an agent brings: what the namespace offers for that,
 * and the caller's own list, read and changed. Always the caller's; nobody reads or changes another user's.
 */
public final class UserToolApiService {

    private final ManagementRuntime runtime;

    public UserToolApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public List<UserToolOffer> getOffers() {
        UserToolCatalogue catalogue = catalogue();
        return catalogue.getBundles().all().stream()
                .map(bundle -> new UserToolOffer(nameOf(bundle), bundle.label(), !bundle.single(), bundle.tools(),
                        catalogue.findConnectionSpec(nameOf(bundle)).map(ConnectionSpec::provider).orElse(null)))
                .toList();
    }

    public List<UserToolView> getUserTools() {
        return service().getUserTools(caller()).stream().map(UserToolView::of).toList();
    }

    public UserToolView getUserTool(String id) {
        return UserToolView.of(stored(id));
    }

    public UserToolView create(UserToolEdit edit) {
        if (edit.toolName() == null || !catalogue().contains(edit.toolName())) {
            throw new IllegalArgumentException("No such tool to add: " + edit.toolName());
        }
        UserTool created = service().create(caller(), NewUserTool.of(edit.toolName())
                .withAlias(edit.alias())
                .withDescription(edit.description())
                .withParams(edit.params())
                .withNeedsApproval(edit.needsApproval())
                .withMembers(membersOf(edit)));
        return edit.enabled() == null || edit.enabled() ? UserToolView.of(created)
                : UserToolView.of(service().setEnabled(caller(), created.id(), false));
    }

    public UserToolView update(String id, UserToolEdit edit) {
        UserTool stored = stored(id);
        service().update(caller(), stored.id(), UserToolChange.of(stored)
                .withAlias(edit.alias())
                .withDescription(edit.description())
                .withParams(edit.params())
                .withEnabled(edit.enabled() == null || edit.enabled())
                .withNeedsApproval(edit.needsApproval()));
        return UserToolView.of(service().updateMembers(caller(), stored.id(), membersOf(edit)));
    }

    public void delete(String id) {
        service().delete(caller(), stored(id).id());
    }

    private UserTool stored(String id) {
        return service().findUserTool(caller(), UserToolId.of(id)).orElseThrow(() -> new RequestRefusedException(
                RequestRefusedException.Reason.NOT_FOUND, "No such user tool"));
    }

    private static Map<String, UserTool.Member> membersOf(UserToolEdit edit) {
        return edit.members() == null ? Map.of() : edit.members();
    }

    /** A set is stored under its key, a single tool under the name of that tool. */
    private static String nameOf(ToolBundles.Bundle bundle) {
        return bundle.single() ? bundle.tools().get(0) : bundle.key();
    }

    private UserId caller() {
        return runtime.scope().user();
    }

    private UserToolService service() {
        return runtime.find(UserToolService.class).orElseThrow(() -> new NotConfiguredException("Storing user tools"));
    }

    private UserToolCatalogue catalogue() {
        return runtime.get(UserToolCatalogue.class);
    }
}
