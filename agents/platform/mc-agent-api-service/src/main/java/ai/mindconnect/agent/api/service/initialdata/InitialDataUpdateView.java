package ai.mindconnect.agent.api.service.initialdata;

import java.util.List;

import ai.mindconnect.agent.management.initialdata.FieldChange;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.InitialDataUpdate;

/**
 * A record this version ships that the namespace does not have ({@code status} NEW) or has differently
 * (CHANGED), with the fields that differ. {@code id} is what an apply request names; {@code type} is llm-config,
 * agent, skill or workflow.
 */
public record InitialDataUpdateView(String id, String type, String name, String status, List<FieldChange> diffs) {

    static InitialDataUpdateView of(InitialDataUpdate update) {
        return new InitialDataUpdateView(update.id(), update.entityType().slug(), update.name(),
                update.status().name(), update.diffs());
    }
}
