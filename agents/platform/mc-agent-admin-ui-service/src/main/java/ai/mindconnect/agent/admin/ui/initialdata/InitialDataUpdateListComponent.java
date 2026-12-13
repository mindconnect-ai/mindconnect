package ai.mindconnect.agent.admin.ui.initialdata;

import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.agent.admin.ui.route.InitialDataUpdateRoutes;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.EntityType;
import ai.mindconnect.agent.admin.ui.common.CollapsibleGroup;
import ai.mindconnect.agent.management.initialdata.FieldChange;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.InitialDataUpdate;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.Status;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiColumn;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiToast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Initial data updates screen: the pending updates by entity type, with Apply per item, per field and for
 * all, answered by patches.
 */
final class InitialDataUpdateListComponent implements UiComponent {

    private final List<InitialDataUpdate> pending;

    public InitialDataUpdateListComponent(List<InitialDataUpdate> pending) {
        this.pending = pending;
    }

    @Override
    public String id() {
        return "initial-data-update-list";
    }

    @Override
    public UiList render() {
        var list = UiList.of(id(), "Initial data updates").icon("refresh");

        if (pending.isEmpty()) {
            list.item(UiList.Item.of("none", "Everything is up to date")
                    .description("No bundled initial data differs from what is stored."));
            return list;
        }

        list.action(applyAll(pending.size()));

        Map<EntityType, List<InitialDataUpdate>> byType = new LinkedHashMap<>();
        for (InitialDataUpdate p : pending) {
            byType.computeIfAbsent(p.entityType(), t -> new ArrayList<>()).add(p);
        }
        byType.forEach((type, typePending) -> {
            String gid = groupId(type);
            var groupList = UiList.of(gid + "-list", "");
            for (InitialDataUpdate p : typePending) {
                groupList.item(updateItem(p));
            }
            list.item(CollapsibleGroup.item(gid, type.label(), typePending.size(), groupList));
        });
        return list;
    }

    public UiPatch afterApply(InitialDataUpdate applied, String message) {
        var patch = UiPatch.of().toast(UiToast.success(message));
        if (pending.isEmpty()) {
            return patch.patch(UiPatch.Operation.replace(id(), render()));
        }
        var stillPending = pending.stream().filter(p -> p.id().equals(applied.id())).findFirst();
        if (stillPending.isPresent() && !stillPending.get().diffs().isEmpty()) {
            InitialDataUpdate p = stillPending.get();
            patch.patch(UiPatch.Operation.replace(diffTableId(p), diffTable(p)));
            patch.patch(UiPatch.Operation.replace(itemSummaryId(p), UiText.of(itemSummaryId(p), itemSummary(p))));
        } else if (stillPending.isEmpty()) {
            long left = pending.stream().filter(p -> p.entityType() == applied.entityType()).count();
            String gid = groupId(applied.entityType());
            if (left == 0) {
                patch.patch(UiPatch.Operation.remove(gid));
            } else {
                patch.patch(UiPatch.Operation.remove(applied.id()));
                String summaryId = CollapsibleGroup.summaryId(gid);
                patch.patch(UiPatch.Operation.replace(summaryId,
                        UiText.of(summaryId, CollapsibleGroup.summary(applied.entityType().label(), (int) left))));
            }
        }
        var applyAll = applyAll(pending.size());
        return patch.patch(UiPatch.Operation.replace(applyAll.getId(), applyAll));
    }

    private static UiAction applyAll(int count) {
        return UiAction.primary("apply-all", "Apply all (" + count + ")")
                .confirm("Apply all " + count + " pending update(s)?")
                .onClick(InitialDataUpdateRoutes.applyAll());
    }

    private static String groupId(EntityType type) {
        return "initial-data-update-group-" + type.slug();
    }

    private static UiList.Item updateItem(InitialDataUpdate p) {
        String badge = p.status() == Status.NEW ? "[NEW]" : "[CHANGED]";
        boolean hasDiff = !p.diffs().isEmpty();
        var item = UiList.Item.of(p.id(), hasDiff ? "" : badge + " " + p.name())
                .action(UiAction.primary("apply", "Apply").icon("check")
                        .confirm("Apply update for '" + p.name() + "'?")
                        .onClick(InitialDataUpdateRoutes.apply(p.id())));

        if (hasDiff) {
            item.content(diffTable(p));
            item.collapsible(itemSummary(p), false, itemSummaryId(p));
        } else {
            item.description(p.status() == Status.NEW
                    ? "New record — will be imported."
                    : "Differs from stored version.");
        }
        return item;
    }

    private static String itemSummary(InitialDataUpdate p) {
        String badge = p.status() == Status.NEW ? "[NEW]" : "[CHANGED]";
        return badge + " " + p.name() + " — " + p.diffs().size() + " field(s)";
    }

    private static String itemSummaryId(InitialDataUpdate p) {
        return p.id() + "-sum";
    }

    private static String diffTableId(InitialDataUpdate p) {
        return "initial-data-update-diff-" + p.id();
    }

    private static UiTable diffTable(InitialDataUpdate p) {
        var table = UiTable.of(diffTableId(p), null).stackOnMobile(true)
                .column(UiColumn.text("field", "Field"))
                .column(UiColumn.text("before", "Before (stored)"))
                .column(UiColumn.text("after", "After (bundled)"))
                .rowAction(UiAction.secondary("apply-field", "Apply").icon("check")
                        .confirm("Apply only this field for '" + p.name() + "'? Everything else stays as stored.")
                        .onClick(InitialDataUpdateRoutes.applyField(p.id(), UiRoute.ROW_ID)));
        table.withCssClass("initial-data-update-diff");
        for (FieldChange d : p.diffs()) {
            table.row(Map.of(
                    "id",     encode(d.field()),
                    "field",  d.field(),
                    "before", d.before() == null ? "—" : d.before(),
                    "after",  d.after()  == null ? "—" : d.after()));
        }
        return table;
    }

    private static String encode(String id) {
        return java.net.URLEncoder.encode(id, java.nio.charset.StandardCharsets.UTF_8);
    }
}
