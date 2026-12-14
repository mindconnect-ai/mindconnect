package ai.mindconnect.agent.admin.ui.vectorstore;

import ai.mindconnect.agent.admin.ui.common.CollapsibleGroup;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.vectorstore.domain.EmbeddingHit;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Vector store detail page, Search tab: the search hits as a table of score, provenance, metadata
 * and text.
 */
final class VectorStoreHitTableComponent implements UiComponent {

    public static final String ID = "vs-search-result";

    private final List<EmbeddingHit> hits;

    public VectorStoreHitTableComponent(List<EmbeddingHit> hits) {
        this.hits = hits;
    }

    public static UiNode failed(String reason) {
        return UiText.of(ID, "Search failed: " + reason).withCssClass("task-card-body");
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public UiNode render() {
        if (hits.isEmpty()) {
            return UiText.of(ID, "No results (store empty, or all hits below Min Score).");
        }
        Set<String> metadataKeysOfAllHits = new TreeSet<>();
        hits.forEach(hit -> metadataKeysOfAllHits.addAll(hit.chunk().metadata().keySet()));

        UiTable table = UiTable.of(ID, "Results (" + hits.size() + ")").stackOnMobile(true)
                .column(UiTable.Column.text("rank", "#"))
                .column(UiTable.Column.text("score", "Score"))
                .column(UiTable.Column.text("chunk", "Chunk"));
        for (String key : metadataKeysOfAllHits) {
            table.column(UiTable.Column.text("m-" + key, CollapsibleGroup.capitalize(key)));
        }
        table.column(UiTable.Column.text("text", "Text"));

        int rank = 1;
        for (EmbeddingHit hit : hits) {
            Map<String, String> metadata = hit.chunk().metadata();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", hit.ref().id() + "#" + hit.chunk().id());
            row.put("rank", String.valueOf(rank++));
            row.put("score", String.format("%.3f", hit.score()));
            row.put("chunk", metadata.getOrDefault("file", hit.ref().id()) + " #" + hit.chunk().ordinal());
            for (String key : metadataKeysOfAllHits) {
                row.put("m-" + key, metadata.getOrDefault(key, ""));
            }
            row.put("text", firstChars(hit.chunk().text()));
            table.row(row);
        }
        return table;
    }

    private static String firstChars(String text) {
        String stripped = text.strip().replace('\n', ' ');
        return stripped.length() > 160 ? stripped.substring(0, 160) + "…" : stripped;
    }
}
