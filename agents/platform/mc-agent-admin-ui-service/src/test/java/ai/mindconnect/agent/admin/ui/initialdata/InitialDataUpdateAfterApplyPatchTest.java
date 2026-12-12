package ai.mindconnect.agent.admin.ui.initialdata;

import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.EntityType;
import ai.mindconnect.agent.management.initialdata.FieldChange;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.InitialDataUpdate;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.Status;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiPatch.Op;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * An apply answers with a patch, not the page: the applied item leaves the
 * list in place and only the counts around it are rewritten.
 */
class InitialDataUpdateAfterApplyPatchTest {

    private static final InitialDataUpdate SCOUT =
            new InitialDataUpdate(EntityType.AGENT, "Scout", Status.NEW, List.of());
    private static final InitialDataUpdate RANGER =
            new InitialDataUpdate(EntityType.AGENT, "Ranger", Status.NEW, List.of());
    private static final InitialDataUpdate DEFAULT_LLM =
            new InitialDataUpdate(EntityType.LLM_CONFIG, "default", Status.CHANGED, List.of(
                    new FieldChange("model", "old-model", "new-model"),
                    new FieldChange("apiKey", "my-real-secret", "bundled-placeholder-key")));

    private static UiPatch afterApply(InitialDataUpdate applied, InitialDataUpdate... stillPending) {
        return new InitialDataUpdateListComponent(List.of(stillPending)).afterApply(applied, "Applied");
    }

    @Test
    void theAppliedItemIsRemovedAndItsSectionCountFollows() {
        UiPatch patch = afterApply(SCOUT, RANGER, DEFAULT_LLM);

        assertThat(patch.getPatches()).extracting(UiPatch.Operation::getOp, UiPatch.Operation::getTargetId)
                .containsExactly(
                        tuple(Op.REMOVE, "agent:Scout"),
                        tuple(Op.REPLACE, "initial-data-update-group-agent-sum"),
                        tuple(Op.REPLACE, "apply-all"));
        assertThat(((UiAction) patch.getPatches().get(2).getNode()).getLabel()).isEqualTo("Apply all (2)");
        assertThat(patch.getToasts()).hasSize(1);
    }

    @Test
    void theLastItemOfATypeTakesItsSectionWithIt() {
        UiPatch patch = afterApply(SCOUT, DEFAULT_LLM);

        assertThat(patch.getPatches()).extracting(UiPatch.Operation::getOp, UiPatch.Operation::getTargetId)
                .containsExactly(
                        tuple(Op.REMOVE, "initial-data-update-group-agent"),
                        tuple(Op.REPLACE, "apply-all"));
    }

    @Test
    void nothingLeftRendersTheUpToDateList() {
        UiPatch patch = afterApply(SCOUT);

        assertThat(patch.getPatches()).extracting(UiPatch.Operation::getOp, UiPatch.Operation::getTargetId)
                .containsExactly(tuple(Op.REPLACE, "initial-data-update-list"));
    }

    @Test
    void aPartlyAppliedRecordKeepsItsItemWithTheRemainingDiff() {
        var rest = new InitialDataUpdate(EntityType.LLM_CONFIG, "default", Status.CHANGED, List.of(
                new FieldChange("apiKey", "my-real-secret", "bundled-placeholder-key")));

        UiPatch patch = afterApply(DEFAULT_LLM, rest, SCOUT);

        assertThat(patch.getPatches()).extracting(UiPatch.Operation::getOp, UiPatch.Operation::getTargetId)
                .containsExactly(
                        tuple(Op.REPLACE, "initial-data-update-diff-llm-config:default"),
                        tuple(Op.REPLACE, "llm-config:default-sum"),
                        tuple(Op.REPLACE, "apply-all"));
    }
}
