package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.admin.ui.route.VectorIndexUiServiceRoutes;
import ai.mindconnect.agent.admin.ui.route.VectorStoreTemplateUiServiceRoutes;
import ai.mindconnect.agent.admin.ui.route.VectorStoreUiServiceRoutes;
import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.StoreScopeLabel;
import ai.mindconnect.agent.admin.ui.component.StoredFileTabComponent;
import ai.mindconnect.agent.api.rest.service.FileUsageService.FileUsage;
import ai.mindconnect.agent.api.rest.service.VectorStoreContents.StoreSummary;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiSection;
import ai.mindconnect.ui.model.UiSectionEntry;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The vector stores overview at {@code /admin/vector-stores}: templates,
 * indexes, stores and the caller's stored files, one tab each.
 */
public final class VectorStoreOverviewPage extends AdminPage {

    public static final String HEADER_ID = "vs-header";

    private final List<VectorStoreTemplate> templates;
    private final List<IndexView> indexes;
    private final String indexesUnavailable;
    private final List<StoreSummary> stores;
    private final List<StoredFile> files;
    private final FileUsage fileUsage;
    private final String tab;

    /**
     * @param indexes            every index the namespace can use; ignored when they could not be listed
     * @param indexesUnavailable why the indexes could not be listed; {@code null} when they could
     * @param stores             the stores the caller may see
     * @param files              the stored files the caller may read
     * @param tab                the tab that opens — after an action, the one it happened in
     */
    public VectorStoreOverviewPage(List<VectorStoreTemplate> templates, List<IndexView> indexes,
                                   String indexesUnavailable, List<StoreSummary> stores, List<StoredFile> files,
                                   FileUsage fileUsage, String tab) {
        this.templates = templates;
        this.indexes = indexes;
        this.indexesUnavailable = indexesUnavailable;
        this.stores = stores;
        this.files = files;
        this.fileUsage = fileUsage;
        this.tab = tab;
    }

    @Override
    public UiPage render() {
        UiTable templateTable = templatesTable();
        UiTable instances = storesTable();
        UiStack filesTab = new StoredFileTabComponent(files, fileUsage).render();

        UiList header = header(tab);

        // Each tab click fetches the header whose action fits that tab.
        UiSection tabSection = UiSection.of("vs-page", null);
        tabSection.getSections().add(UiSectionEntry.of("templates", "Templates", templateTable).icon("database")
                .onClick(VectorStoreUiServiceRoutes.header("templates")));
        tabSection.getSections().add(UiSectionEntry.of("indexes", "Indexes", indexesTable()).icon("server")
                .onClick(VectorStoreUiServiceRoutes.header("indexes")));
        tabSection.getSections().add(UiSectionEntry.of("stores", "Stores", instances).icon("server")
                .onClick(VectorStoreUiServiceRoutes.header("stores")));
        tabSection.getSections().add(UiSectionEntry.of("files", "Files", filesTab).icon("file")
                .onClick(VectorStoreUiServiceRoutes.header("files")));
        tabSection.initialSection(tab);

        UiStack page = UiStack.of("vs-shell").child(header).child(tabSection);
        return UiPage.of(VectorStoreUiServiceRoutes.LIST.url(), page);
    }

    /**
     * A UiList with no items on purpose: it renders the same icon, title and
     * action bar as the other screens, which UiSection cannot. The action
     * follows the active tab; Files has none.
     */
    public static UiList header(String tab) {
        UiList header = UiList.of(HEADER_ID, "Vector Stores").icon("database");
        String active = tab == null ? "templates" : tab;
        if ("stores".equals(active)) {
            header.action(UiAction.primary("new-store", "New Store").icon("add")
                    .onClick(VectorStoreUiServiceRoutes.newStore()));
        } else if ("templates".equals(active)) {
            header.action(UiAction.primary("new-template", "New Template").icon("add")
                    .onClick(VectorStoreTemplateUiServiceRoutes.newForm()));
        } else if ("indexes".equals(active)) {
            header.action(UiAction.primary("new-index", "New Index").icon("add")
                    .onClick(VectorIndexUiServiceRoutes.newForm()));
        }
        return header;
    }

    private UiTable templatesTable() {
        UiTable table = UiTable.of("vs-templates", null).stackOnMobile(true)
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("embedding", "Embedding Config"))
                .column(UiTable.Column.text("index", "Index"))
                .column(UiTable.Column.text("workflow", "Ingestion Workflow"))
                .column(UiTable.Column.text("description", "Description"))
                .rowAction(UiAction.secondary("edit", "Edit").icon("edit")
                        .onClick(VectorStoreTemplateUiServiceRoutes.editFormRow()))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this template? Existing stores keep their copied settings.")
                        .onClick(VectorStoreTemplateUiServiceRoutes.deleteRow()));
        for (VectorStoreTemplate t : templates) {
            table.row(Map.of(
                    "id", t.name(),
                    "name", VectorStoreTemplate.DEFAULT.equals(t.name()) ? t.name() + " (built-in)" : t.name(),
                    "embedding", t.embeddingConfig(),
                    "index", t.effectiveIndex(),
                    "workflow", t.ingestionWorkflow().orElse(""),
                    "description", t.metadata().getOrDefault("description", "")));
        }
        return table;
    }

    private UiTable storesTable() {
        UiTable table = UiTable.of("vs-instances", null).stackOnMobile(true)
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("template", "Template"))
                .column(UiTable.Column.text("scope", "Scope"))
                .column(UiTable.Column.text("index", "Index"))
                .column(UiTable.Column.text("entries", "Entries"))
                .column(UiTable.Column.text("chunks", "Chunks"))
                .rowAction(UiAction.secondary("view", "View").icon("show")
                        .onClick(VectorStoreUiServiceRoutes.detailRow(null, null)))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this store? Its documents go with it; stored files stay searchable "
                                + "in the other stores and chats that list them.")
                        .onClick(VectorStoreUiServiceRoutes.deleteStoreRow()));
        for (StoreSummary summary : stores) {
            VectorStoreDefinition definition = summary.definition();
            table.row(Map.of(
                    "id", definition.name(),
                    "name", definition.name(),
                    "template", definition.templateName().orElse(""),
                    "scope", StoreScopeLabel.of(definition.scope()),
                    "index", summary.index(),
                    "entries", summary.entries().isPresent() ? String.valueOf(summary.entries().getAsLong()) : "?",
                    "chunks", summary.chunks().isPresent() ? String.valueOf(summary.chunks().getAsLong()) : "?"));
        }
        return table;
    }

    /** Every index the namespace can use: where it lives, which templates name it. */
    private UiNode indexesTable() {
        if (indexesUnavailable != null) {
            return UiText.of("vs-indexes", "The indexes cannot be listed: " + indexesUnavailable)
                    .withCssClass("task-card-body");
        }
        UiTable table = UiTable.of("vs-indexes", null).stackOnMobile(true)
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("where", "Where"))
                .column(UiTable.Column.text("templates", "Templates"))
                .column(UiTable.Column.text("description", "Description"))
                .rowAction(UiAction.secondary("edit", "Edit").icon("edit")
                        .onClick(VectorIndexUiServiceRoutes.editFormRow()))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this index definition? Stores naming it can no longer be searched; a "
                                + "built-in index goes back to the server's settings. The chunks stay where they are.")
                        .onClick(VectorIndexUiServiceRoutes.deleteRow()));
        for (IndexView info : indexes) {
            IndexDefinition index = info.definition();
            String usedBy = templates.stream().filter(t -> index.name().equals(t.effectiveIndex()))
                    .map(VectorStoreTemplate::name).collect(Collectors.joining(", "));
            table.row(Map.of(
                    "id", index.name(),
                    "name", index.name() + (info.builtIn() ? " (built-in)" : ""),
                    "where", info.location(),
                    "templates", usedBy.isEmpty() ? "—" : usedBy,
                    "description", index.description()));
        }
        return table;
    }
}
