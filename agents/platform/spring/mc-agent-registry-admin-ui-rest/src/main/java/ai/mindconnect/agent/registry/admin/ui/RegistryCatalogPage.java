package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.domain.ImportedItem;
import ai.mindconnect.agent.registry.domain.RegistryEntry;
import ai.mindconnect.agent.registry.domain.RegistryIndex;
import ai.mindconnect.agent.registry.domain.RegistryItemType;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiIcon;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Registry admin UI: the catalog of one registry, searched, filtered by kind and filed in rubrics,
 * with import buttons per row and per rubric.
 */
final class RegistryCatalogPage {

    static final String STACK_ID = "registry-browse-stack";
    private static final String FORM_ID = "registry-browse-search";
    static final String CATALOG_CSS_CLASS = "registry-catalog";

    static final List<RegistryItemType> GROUP_ORDER = List.of(
            RegistryItemType.AGENT, RegistryItemType.LLM_CONFIG,
            RegistryItemType.WORKFLOW, RegistryItemType.SKILL, RegistryItemType.PACKAGE);

    private final RegistrySource source;
    private final RegistryIndex index;
    private final List<RegistryEntry> entries;
    private final String query;
    private final RegistryItemType type;
    private final Function<RegistryEntry, RegistryService.EntryStatus> statusOfEntry;
    private final RegistryOutcome lastImportOutcome;

    RegistryCatalogPage(RegistrySource source, RegistryIndex index, List<RegistryEntry> entries,
                       String query, RegistryItemType type,
                       Function<RegistryEntry, RegistryService.EntryStatus> statusOfEntry,
                       RegistryOutcome lastImportOutcome) {
        this.source = source;
        this.index = index;
        this.entries = entries;
        this.query = query;
        this.type = type;
        this.statusOfEntry = statusOfEntry;
        this.lastImportOutcome = lastImportOutcome;
    }

    UiPage render() {
        return UiPage.of(RegistryListPage.BASE + "/" + source.id().value(), content());
    }

    private UiNode content() {
        String id = source.id().value();

        UiForm search = UiForm.of(FORM_ID, null);
        search.field(UiField.text("q", "", query)
                .asEditable()
                .icon("search")
                .placeholder("Search " + title() + "…")
                .onChange(RegistryCatalogRoutes.search(FORM_ID, id)));
        search.field(UiField.select("type", "", type == null ? "" : type.wireName(), typeOptions())
                .asEditable()
                .onChange(RegistryCatalogRoutes.search(FORM_ID, id)));

        UiList list = UiList.of("registry-entries", title()).icon("box");
        list.headerExtra(search);
        list.action(UiAction.secondary("refresh", "Refresh").icon("refresh")
                .onClick(RegistryCatalogRoutes.refresh(id)));
        list.action(UiAction.secondary("back", "All registries").icon("back")
                .onClick(RegistrySourceRoutes.list()));

        if (entries.isEmpty()) {
            list.item(UiList.Item.of("none", index.entries().isEmpty()
                            ? "This registry is empty"
                            : "Nothing matches")
                    .description(index.entries().isEmpty()
                            ? "Its index lists no entries. "
                                    + (source.repositoryUrl() != null
                                            ? source.repositoryUrl() : source.coordinates())
                            : "Try a shorter search term, or another kind."));
            return lastImportReportAboveCatalog(list);
        }

        boolean searchOrKindFilterActive = type != null || (query != null && !query.isBlank());
        Set<RegistryItemType> touched = touchedByImport();
        addGrouped(list, "registry-group-", entries, kind -> searchOrKindFilterActive || touched.contains(kind),
                entry -> row(id, entry), (kind, group) -> rubricActions(id, kind, group));
        if (index.unknownEntries() > 0) {
            list.item(UiList.Item.of("unknown-entries", unknownEntriesLine(index.unknownEntries()))
                    .icon("info")
                    .description("The registry lists them for a newer Mindconnect than this one; "
                            + "they are not shown."));
        }
        return lastImportReportAboveCatalog(list);
    }

    private UiNode lastImportReportAboveCatalog(UiList list) {
        UiStack stack = UiStack.of(STACK_ID);
        if (lastImportOutcome == null) {
            return stack.child(list);
        }
        if (lastImportOutcome.whyNotRun() != null) {
            stack.child(ImportReportComponent.note("registry-browse-error", "✗ " + lastImportOutcome.whyNotRun()));
        }
        if (lastImportOutcome.report() != null) {
            stack.child(ImportReportComponent.report("registry-browse-report", lastImportOutcome.headline(),
                    lastImportOutcome.report()));
        }
        return stack.child(list);
    }

    private Set<RegistryItemType> touchedByImport() {
        if (lastImportOutcome == null) {
            return Set.of();
        }
        Set<RegistryItemType> kinds = EnumSet.noneOf(RegistryItemType.class);
        if (lastImportOutcome.rubricToUnfold() != null) {
            kinds.add(lastImportOutcome.rubricToUnfold());
        }
        if (lastImportOutcome.report() != null) {
            lastImportOutcome.report().items().stream().map(ImportedItem::type)
                    .filter(Objects::nonNull).forEach(kinds::add);
        }
        return kinds;
    }

    static String unknownEntriesLine(int count) {
        return count == 1 ? "1 entry of a kind this version does not know"
                : count + " entries of a kind this version does not know";
    }

    private UiList.Item row(String id, RegistryEntry entry) {
        RegistryService.EntryStatus entryStatus = statusOfEntry.apply(entry);
        UiList.Item item = UiList.Item.of("entry-" + entry.id(), entry.name())
                .labelNode(header(entry, entryStatus))
                .description(kindVersionAuthorDescription(entry))
                .onClick(RegistryCatalogRoutes.entry(id, entry.id()));
        if (!entryStatus.installable()) {
            return item;
        }
        if (entryStatus.present()) {
            item.action(UiAction.danger("overwrite-" + entry.id(), "Overwrite")
                    .icon("refresh")
                    .confirm("Replace what is here with '" + entry.name() + "' from "
                            + source.coordinates() + "? Entities of the same name are "
                            + "overwritten, keeping their local ids. What it requires and is "
                            + "already here stays as it is.")
                    .onClick(RegistryCatalogRoutes.install(FORM_ID, id, entry.id(), "OVERWRITE")));
        } else {
            item.action(UiAction.primary("import-" + entry.id(), "Import")
                    .icon("download")
                    .onClick(RegistryCatalogRoutes.install(FORM_ID, id, entry.id(), "SKIP_EXISTING")));
        }
        return item;
    }

    private List<UiAction> rubricActions(String id, RegistryItemType kind, List<RegistryEntry> group) {
        if (kind == RegistryItemType.PACKAGE) {
            return List.of();
        }
        List<RegistryEntry> missing = group.stream().filter(entry -> {
            RegistryService.EntryStatus entryStatus = statusOfEntry.apply(entry);
            return entryStatus.installable() && !entryStatus.present();
        }).toList();
        if (missing.isEmpty()) {
            return List.of();
        }
        String entriesToImportPhrase = missing.size() == 1 ? "the 1 entry" : "the " + missing.size() + " entries";
        return List.of(UiAction.secondary("import-missing-" + kind.wireName(),
                        "Import missing (" + missing.size() + ")")
                .icon("download")
                .confirm("Import " + entriesToImportPhrase + " of " + groupTitle(kind) + " in "
                        + source.coordinates() + " that are not here yet? "
                        + "What is already here is left alone.")
                .onClick(RegistryCatalogRoutes.installGroup(FORM_ID, id, kind.wireName())));
    }

    private static UiNode header(RegistryEntry entry, RegistryService.EntryStatus entryStatus) {
        UiStack head = UiStack.of("entry-head-" + entry.id())
                .direction(UiStack.Direction.HORIZONTAL)
                .gap(8)
                .<UiStack>withCssClass("registry-entry-head")
                .child(UiIcon.of("entry-icon-" + entry.id(), iconFor(entry.type())))
                .child(UiText.of("entry-name-" + entry.id(), entry.name()));
        if (!entryStatus.installable()) {
            head.child(badge(entry, "unavailable", "Not installable here"));
        } else if (entryStatus.present()) {
            head.child(badge(entry, "present", "Already here"));
        }
        return head;
    }

    private static UiText badge(RegistryEntry entry, String state, String text) {
        return UiText.of("entry-state-" + entry.id(), text)
                .withCssClass("registry-entry-badge registry-entry-badge--" + state);
    }

    static void addGrouped(UiList list, String idPrefix, List<RegistryEntry> entries,
                           Predicate<RegistryItemType> open,
                           Function<RegistryEntry, UiList.Item> row,
                           BiFunction<RegistryItemType, List<RegistryEntry>, List<UiAction>> rubricActions) {
        list.withCssClass(CATALOG_CSS_CLASS);
        Map<RegistryItemType, List<RegistryEntry>> byType = new LinkedHashMap<>();
        for (RegistryItemType kind : GROUP_ORDER) {
            List<RegistryEntry> ofKind = entries.stream().filter(e -> e.type() == kind).toList();
            if (!ofKind.isEmpty()) {
                byType.put(kind, ofKind);
            }
        }
        for (Map.Entry<RegistryItemType, List<RegistryEntry>> group : byType.entrySet()) {
            String rubricId = idPrefix + group.getKey().wireName();
            UiList groupList = UiList.of(rubricId + "-list", "");
            group.getValue().forEach(entry -> groupList.item(row.apply(entry)));
            UiList.Item rubric = UiList.Item.of(rubricId, "")
                    .content(groupList)
                    .collapsible(groupTitle(group.getKey()) + "  (" + group.getValue().size() + ")",
                            open.test(group.getKey()), rubricId + "-sum");
            rubricActions.apply(group.getKey(), group.getValue()).forEach(rubric::action);
            list.item(rubric);
        }
    }

    static String groupTitle(RegistryItemType type) {
        return switch (type) {
            case AGENT -> "Agents";
            case LLM_CONFIG -> "LLM configs";
            case WORKFLOW -> "Workflows";
            case SKILL -> "Skills";
            case PACKAGE -> "Packages";
        };
    }

    private String title() {
        String registryName = index.name() != null && !index.name().isBlank()
                ? index.name() : source.name();
        return registryName + " — " + source.coordinates();
    }

    private static String kindVersionAuthorDescription(RegistryEntry entry) {
        return entry.subtitle() + shortDescription(entry);
    }

    static String shortDescription(RegistryEntry entry) {
        if (entry.description() == null || entry.description().isBlank()) {
            return "";
        }
        String description = entry.description().strip();
        if (description.length() > 180) {
            description = description.substring(0, 180) + "…";
        }
        return " · " + description;
    }

    private static List<UiField.Option> typeOptions() {
        List<UiField.Option> options = new ArrayList<>();
        options.add(UiField.Option.of("", "Everything"));
        for (RegistryItemType value : RegistryItemType.values()) {
            options.add(UiField.Option.of(value.wireName(), value.label()));
        }
        return options;
    }

    static String iconFor(RegistryItemType type) {
        return switch (type) {
            case LLM_CONFIG -> "ai";
            case AGENT -> "bot";
            case WORKFLOW -> "branch";
            case SKILL -> "graduation-cap";
            case PACKAGE -> "box";
        };
    }
}
