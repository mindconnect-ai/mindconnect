package ai.mindconnect.agent.admin.ui.extension;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiToast;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Extensions screen: the endpoints that list the extensions and switch them per namespace or for a
 * whole brand.
 */
@UiEndpoint(name = "Extension", value = ExtensionListPage.NAVIGATE, routes = "ai.mindconnect.agent.admin.ui.route")
public class ExtensionUiService {

    private final ExtensionService extensionService;
    private final Function<List<ExtensionManifest>, ExtensionListPage.Classpath> classpathAudit;
    private final Supplier<List<String>> seedWhatTheSwitchMadeDueHere;

    public ExtensionUiService(ExtensionService extensionService,
                              Function<List<ExtensionManifest>, ExtensionListPage.Classpath> classpathAudit,
                              Supplier<List<String>> seedWhatTheSwitchMadeDueHere) {
        this.extensionService = extensionService;
        this.classpathAudit = classpathAudit;
        this.seedWhatTheSwitchMadeDueHere = seedWhatTheSwitchMadeDueHere;
    }

    @UiGet
    public UiPage list() {
        List<ExtensionService.Status> statuses = extensionService.list();
        return new ExtensionListPage(statuses, extensionService.registry().problems(),
                classpathAudit.apply(statuses.stream().map(ExtensionService.Status::manifest).toList()),
                extensionService.inBrandNamespace()).render();
    }

    @UiPost("/{id}/enable")
    public UiPage enable(@UiValue UserId me, String id) {
        return decide(me, id, true);
    }

    @UiPost("/{id}/disable")
    public UiPage disable(@UiValue UserId me, String id) {
        return decide(me, id, false);
    }

    @UiPost("/{id}/reset")
    public UiPage reset(String id) {
        return attempt(id, "Reset", "Not reset", extensionId -> {
            extensionService.reset(extensionId);
            return "'" + name(extensionId) + "' is back to its default here.";
        });
    }

    @UiPost("/{id}/brand/enable")
    public UiPage enableForBrand(@UiValue UserId me, String id) {
        return decideForBrand(me, id, true);
    }

    @UiPost("/{id}/brand/disable")
    public UiPage disableForBrand(@UiValue UserId me, String id) {
        return decideForBrand(me, id, false);
    }

    @UiPost("/{id}/brand/lock")
    public UiPage lockForBrand(@UiValue UserId me, String id) {
        return lock(me, id, true);
    }

    @UiPost("/{id}/brand/unlock")
    public UiPage unlockForBrand(@UiValue UserId me, String id) {
        return lock(me, id, false);
    }

    @UiPost("/{id}/brand/reset")
    public UiPage resetForBrand(String id) {
        return attempt(id, "Reset", "Not reset", extensionId -> {
            extensionService.resetBrand(extensionId);
            return "'" + name(extensionId) + "' is back to its default for the brand.";
        });
    }

    private UiPage decide(UserId me, String id, boolean enabled) {
        return attempt(id, "Changed", "Not changed", extensionId -> {
            if (enabled) extensionService.enable(extensionId, me);
            else extensionService.disable(extensionId, me);
            return "'" + name(extensionId) + "' is now " + (enabled ? "on" : "off") + " in this namespace.";
        });
    }

    private UiPage decideForBrand(UserId me, String id, boolean enabled) {
        return attempt(id, "Changed", "Not changed", extensionId -> {
            boolean locked = extensionService.find(extensionId)
                    .flatMap(ExtensionService.Status::brandDecision).map(d -> d.locked()).orElse(false);
            extensionService.decideForBrand(extensionId, enabled, locked, me);
            return "'" + name(extensionId) + "' is now " + (enabled ? "on" : "off") + " for the brand "
                    + extensionService.currentBrand().orElse("") + ".";
        });
    }

    private UiPage lock(UserId me, String id, boolean locked) {
        return attempt(id, locked ? "Locked" : "Unlocked", "Not changed", extensionId -> {
            extensionService.lockForBrand(extensionId, locked, me);
            return locked
                    ? "'" + name(extensionId) + "' is locked for the brand: its namespaces cannot override."
                    : "'" + name(extensionId) + "' is unlocked: the brand's namespaces may decide for themselves.";
        });
    }

    private UiPage attempt(String id, String okTitle, String failTitle, Act act) {
        try {
            String message = act.apply(ExtensionId.of(id)) + sentenceNamingWhatWasSeeded();
            return list().toast(UiToast.success(message).title(okTitle));
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException e) {
            return list().toast(UiToast.error(e.getMessage()).title(failTitle));
        }
    }

    private String sentenceNamingWhatWasSeeded() {
        List<String> installed = seedWhatTheSwitchMadeDueHere.get();
        return installed.isEmpty() ? "" : " Installed here: " + String.join(", ", installed) + ".";
    }

    @FunctionalInterface
    private interface Act {
        String apply(ExtensionId id);
    }

    private String name(ExtensionId id) {
        return extensionService.find(id).map(status -> status.manifest().name()).orElse(id.value());
    }
}
