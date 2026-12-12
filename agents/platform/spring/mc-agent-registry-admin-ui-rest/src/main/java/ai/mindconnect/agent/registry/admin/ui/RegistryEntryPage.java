package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.domain.ImportReport;
import ai.mindconnect.agent.registry.domain.RegistryEntry;
import ai.mindconnect.agent.registry.domain.RegistryIndex;
import ai.mindconnect.agent.registry.domain.RegistryItemType;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiSection;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Registry admin UI: one registry entry with what importing it would do, its package contents to
 * tick, and the report after an import.
 */
final class RegistryEntryPage {

    static final String STACK_ID = "registry-entry-stack";
    static final String CONTENTS_TAB_CHECKBOXES_ID = "registry-package-selection";
    static final String INCLUDE_CHECKBOX_NAME_PREFIX = "include-";
    private static final int USED_BY_NAMES_BEFORE_COUNT = 3;

    private final RegistrySource source;
    private final RegistryIndex index;
    private final RegistryEntry entry;
    private final Function<RegistryEntry, RegistryService.EntryStatus> statusOfEntry;
    private final RegistryService.PackageContents packageContents;
    private final String whyContentsUnreadable;
    private final Set<String> untickedEntryIdsOrNullBeforeAnyChoice;
    private final ImportReport importReportOnceRun;
    private final String error;

    RegistryEntryPage(RegistrySource source, RegistryIndex index, RegistryEntry entry,
                      Function<RegistryEntry, RegistryService.EntryStatus> statusOfEntry,
                      RegistryService.PackageContents packageContents, String whyContentsUnreadable,
                      Set<String> excluded, ImportReport importReportOnceRun, String error) {
        this.source = source;
        this.index = index;
        this.entry = entry;
        this.statusOfEntry = statusOfEntry;
        this.packageContents = packageContents;
        this.whyContentsUnreadable = whyContentsUnreadable;
        this.untickedEntryIdsOrNullBeforeAnyChoice = excluded == null ? null : Set.copyOf(excluded);
        this.importReportOnceRun = importReportOnceRun;
        this.error = error;
    }

    UiPage render() {
        return UiPage.of(RegistryListPage.BASE + "/" + source.id().value() + "/entry/" + entry.id(), content());
    }

    private UiNode content() {
        String id = source.id().value();
        UiDetail detail = details();
        List<UiAction> actions = actions(id);

        UiStack stack = UiStack.of(STACK_ID);
        stack.child(foreignRepositoryWarning());
        if (entry.type() == RegistryItemType.PACKAGE) {
            UiList header = UiList.of("registry-entry-header", entry.name())
                    .icon(RegistryBrowsePage.iconFor(entry.type()));
            actions.forEach(header::action);
            stack.child(header);
            stack.child(UiSection.of("registry-entry-tabs", null)
                    .section("details", "Details", detail)
                    .section("contents", contentsTitle(), contentsList(id)));
        } else {
            actions.forEach(detail::action);
            stack.child(detail);
        }
        if (error != null) {
            stack.child(ImportReportComponent.note("registry-entry-error", "✗ " + error));
        }
        if (importReportOnceRun != null) {
            stack.child(reportNode());
        }
        return stack;
    }

    private String contentsTitle() {
        return packageContents == null ? "Contents" : "Contents (" + packageContents.members().size() + ")";
    }

    private UiStack contentsList(String id) {
        UiList list = UiList.of("registry-package-contents", "");
        UiStack selection = UiStack.of(CONTENTS_TAB_CHECKBOXES_ID);
        if (packageContents != null && !packageContents.members().isEmpty()) {
            selection.child(UiText.of("registry-package-legend",
                            "Import installs the included entries that are new; Import and overwrite "
                                    + "also replaces those already here; Remove deletes the included "
                                    + "entries that are here. What is not included is left alone — and "
                                    + "what something outside the package still uses starts not included.")
                    .<UiText>withCssClass("registry-package-legend"));
        }
        selection.child(list);
        if (packageContents == null) {
            list.item(UiList.Item.of("contents-unreadable", "The package manifest could not be read")
                    .description(whyContentsUnreadable != null ? whyContentsUnreadable : entry.path()));
            return selection;
        }
        if (packageContents.members().isEmpty() && packageContents.unresolved().isEmpty()) {
            list.item(UiList.Item.of("contents-empty", "The package lists nothing"));
            return selection;
        }
        RegistryBrowsePage.addGrouped(list, "registry-package-group-", packageContents.members(),
                kind -> true, member -> member(id, member), (kind, group) -> List.of());
        for (String missing : packageContents.unresolved()) {
            list.item(UiList.Item.of("unresolved-" + missing, missing)
                    .icon("warning")
                    .description("Named by the package, but not in this registry's index — "
                            + "an import skips it"));
        }
        return selection;
    }

    private UiList.Item member(String id, RegistryEntry member) {
        UiList.Item item = UiList.Item.of("member-" + member.id(), member.name())
                .icon(RegistryBrowsePage.iconFor(member.type()));
        if (index.find(member.id()).isPresent()) {
            item.onClick(RegistryCatalogRoutes.entry(id, member.id()));
        }
        RegistryService.EntryStatus memberStatus = statusOfEntry.apply(member);
        String state;
        String stateClass;
        if (!memberStatus.installable()) {
            state = "This installation cannot import this kind";
            stateClass = "registry-member-state registry-member-state--unavailable";
        } else if (memberStatus.present()) {
            state = "Already here";
            stateClass = "registry-member-state registry-member-state--present";
        } else {
            state = "New";
            stateClass = "registry-member-state registry-member-state--new";
        }
        List<String> usedBy = packageContents.usedBy(member.id());
        UiStack body = UiStack.of("member-body-" + member.id())
                .<UiStack>withCssClass("registry-member-body");
        if (memberStatus.installable()) {
            boolean included = untickedEntryIdsOrNullBeforeAnyChoice == null ? usedBy.isEmpty() : !untickedEntryIdsOrNullBeforeAnyChoice.contains(member.id());
            body.child(UiStack.of("member-include-" + member.id())
                    .<UiStack>withCssClass("registry-member-include")
                    .child(UiField.bool(INCLUDE_CHECKBOX_NAME_PREFIX + member.id(), "Include", included).asEditable()));
        }
        body.child(UiText.of("member-state-" + member.id(), state).<UiText>withCssClass(stateClass));
        if (!usedBy.isEmpty()) {
            body.child(UiText.of("member-used-by-" + member.id(), usedByLine(usedBy))
                    .<UiText>withCssClass("registry-member-used-by"));
        }
        body.child(UiText.of("member-desc-" + member.id(),
                        member.subtitle() + RegistryBrowsePage.shortDescription(member))
                .<UiText>withCssClass("registry-member-desc"));
        return item.content(body);
    }

    static String usedByLine(List<String> users) {
        int shown = Math.min(users.size(), USED_BY_NAMES_BEFORE_COUNT);
        String line = "Used by " + String.join(", ", users.subList(0, shown));
        return users.size() > shown ? line + " and " + (users.size() - shown) + " more" : line;
    }

    static Set<String> excludedFrom(Map<String, Object> body) {
        Set<String> excluded = new LinkedHashSet<>();
        if (body == null) {
            return excluded;
        }
        body.forEach((key, value) -> {
            if (key.startsWith(INCLUDE_CHECKBOX_NAME_PREFIX) && Boolean.FALSE.equals(asBoolean(value))) {
                excluded.add(key.substring(INCLUDE_CHECKBOX_NAME_PREFIX.length()));
            }
        });
        return excluded;
    }

    private static Boolean asBoolean(Object value) {
        if (value instanceof Boolean b) return b;
        if (value == null) return null;
        String text = value.toString().strip();
        return text.equalsIgnoreCase("true") || text.equalsIgnoreCase("on") ? Boolean.TRUE
                : text.equalsIgnoreCase("false") ? Boolean.FALSE : null;
    }

    private List<UiAction> actions(String id) {
        List<UiAction> actions = new ArrayList<>();
        RegistryService.EntryStatus entryStatus = statusOfEntry.apply(entry);
        String payload = entry.type() == RegistryItemType.PACKAGE ? CONTENTS_TAB_CHECKBOXES_ID : null;
        if (entryStatus.installable()) {
            actions.add(UiAction.primary("import", entryStatus.present() ? "Import, keep mine" : "Import")
                    .icon("download")
                    .confirm(confirmation(entryStatus))
                    .onClick(RegistryCatalogRoutes.importEntry(payload, id, entry.id(), "SKIP_EXISTING")));
            actions.add(UiAction.danger("overwrite", "Import and overwrite")
                    .icon("refresh")
                    .confirm("Replace what is here with '" + entry.name() + "' from "
                            + source.coordinates() + "? Entities of the same name are "
                            + "overwritten, keeping their local ids. What it requires and is "
                            + "already here stays as it is.")
                    .onClick(RegistryCatalogRoutes.importEntry(payload, id, entry.id(), "OVERWRITE")));
        }
        if (entry.type() == RegistryItemType.PACKAGE) {
            actions.add(UiAction.danger("remove", "Remove")
                    .icon("delete")
                    .confirm("Delete the included entries of '" + entry.name() + "' from this "
                            + "installation? Entries that are not included stay. Anything else "
                            + "that uses a deleted agent, workflow or LLM config stops working.")
                    .onClick(RegistryCatalogRoutes.removeEntry(payload, id, entry.id())));
        }
        actions.add(UiAction.secondary("back", "Back to " + source.name()).icon("back")
                .onClick(RegistryCatalogRoutes.browse(id)));
        return actions;
    }

    private UiDetail details() {
        UiDetail detail = UiDetail.of("registry-entry", entry.name())
                .icon(RegistryBrowsePage.iconFor(entry.type()));
        detail.field(UiField.text("type", "Kind", entry.type().label()));
        if (entry.version() != null) {
            detail.field(UiField.text("version", "Version", entry.version()));
        }
        if (entry.author() != null) {
            detail.field(UiField.text("author", "Author", entry.author()));
        }
        if (entry.description() != null) {
            detail.field(UiField.textarea("description", "Description", entry.description()));
        }
        if (!entry.tags().isEmpty()) {
            detail.field(UiField.text("tags", "Tags", String.join(", ", entry.tags())));
        }
        if (!entry.requires().isEmpty()) {
            detail.field(UiField.text("requires", "Also imports",
                            String.join(", ", entry.requires()))
                    .hint("Installed first, in this order."));
        }
        detail.field(UiField.text("origin", "From",
                source.coordinates() + " · " + entry.path()));
        if (entry.homepage() != null) {
            detail.field(UiField.text("homepage", "Homepage", entry.homepage()));
        }

        if (!statusOfEntry.apply(entry).installable()) {
            detail.field(UiField.text("state", "State",
                            "This installation cannot import " + entry.type().label().toLowerCase(Locale.ROOT) + "s")
                    .hint("No installer for this kind is wired in — the module that owns the "
                            + "entity contributes one."));
        }
        return detail;
    }

    private String confirmation(RegistryService.EntryStatus entryStatus) {
        return entryStatus.present()
                ? "Import '" + entry.name() + "' from " + source.coordinates()
                        + "? What is already here of the same name is kept."
                : "Import '" + entry.name() + "' from " + source.coordinates() + "?";
    }

    private UiNode foreignRepositoryWarning() {
        String text = switch (entry.type()) {
            case AGENT -> "An agent is a system prompt and a tool list somebody else wrote. "
                    + "Imported, it runs on this installation's models with this installation's "
                    + "tools. Read its prompt before you let it run.";
            case WORKFLOW -> "A workflow is executable: its steps call tools, agents and scripts "
                    + "on this installation. Read it before you run it.";
            case LLM_CONFIG -> "An LLM config names a provider and a base URL — the address this "
                    + "installation would send prompts to. An API key in the file is dropped on "
                    + "import; set your own, or point the config at a ${ENV_VAR}.";
            case SKILL -> "A skill is instructions an agent loads on demand — steps to follow, "
                    + "commands to run, files to write. Imported, it is offered to every agent "
                    + "whose skills mode is ALL. Read it before you let an agent load it."
                    + "\nA skill from a registry is its SKILL.md alone: files beside it in the "
                    + "repository are not brought along.";
            case PACKAGE -> "A package installs several entities at once — agents with their "
                    + "prompts, workflows that run, the LLM configs they point at. Nothing is "
                    + "run by importing it, but everything in it is here afterwards.";
        };
        String origin = source.repositoryUrl() != null ? source.repositoryUrl() : source.coordinates();
        return ImportReportComponent.note("registry-entry-warning", text + "\nFrom " + origin + ".");
    }

    private UiNode reportNode() {
        return ImportReportComponent.report("registry-entry-report", null, importReportOnceRun);
    }
}
