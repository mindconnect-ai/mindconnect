package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.page.ExtensionsPage;
import ai.mindconnect.extension.adapter.classpath.ContributionChecker;
import ai.mindconnect.extension.adapter.classpath.ExtensionAudit;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiToast;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The Extensions screen: what the classpath brought, and the switches —
 * per namespace, and from a brand's own namespace for the whole brand.
 *
 * <p>The brand's switches are offered only while working in the brand's own
 * namespace; that they are taken only from there, the extension service sees
 * to. After a switch the namespace at hand gets the content now due right
 * away, every other namespace on its next use.
 */
@UiEndpoint(name = "Extension", value = ExtensionsPage.NAVIGATE, routes = "ai.mindconnect.agent.admin.ui.route")
public class ExtensionUiService {

    private final ExtensionService extensionService;
    /** What the classpath brought that no manifest claims; a clean audit where nobody looked. */
    private final Supplier<ExtensionAudit> audit;
    /** Empty on a host that checks no contributions. */
    private final Supplier<Optional<ContributionChecker>> checker;
    /** Seeds what a switch made due in the namespace at hand, and names what it installed. */
    private final Supplier<List<String>> seedHere;

    public ExtensionUiService(ExtensionService extensionService, Supplier<ExtensionAudit> audit,
                              Supplier<Optional<ContributionChecker>> checker, Supplier<List<String>> seedHere) {
        this.extensionService = extensionService;
        this.audit = audit;
        this.checker = checker;
        this.seedHere = seedHere;
    }

    @UiGet
    public UiPage list() {
        List<ExtensionService.Status> statuses = extensionService.list();
        Map<String, ContributionChecker.Report> reports = checker.get()
                .map(check -> check.checkAll(statuses.stream().map(ExtensionService.Status::manifest).toList()))
                .orElse(Map.of());
        return new ExtensionsPage(statuses, extensionService.registry().problems(), audit.get().unmanaged(), reports,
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

    /** Forgets the namespace's decision: the extension is back to the brand's, or the manifest's. */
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
            String message = act.apply(ExtensionId.of(id)) + installed();
            return list().toast(UiToast.success(message).title(okTitle));
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException e) {
            return list().toast(UiToast.error(e.getMessage()).title(failTitle));
        }
    }

    /** Seeds what the switch made due here; a sentence naming it, or nothing. */
    private String installed() {
        List<String> installed = seedHere.get();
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
