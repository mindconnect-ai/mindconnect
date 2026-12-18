package ai.mindconnect.workflow.execution;

import ai.mindconnect.workflow.domain.BlockData;
import ai.mindconnect.workflow.domain.IfData;

/** Runs the first matching branch, or the else-block, as an inline {@link BlockStep}. */
public class IfStep extends BaseStepInstance<IfData> {

    /**
     * The branch that suspended, if any; without it a resume would re-evaluate
     * the condition and repeat the branch from its first step.
     */
    @lombok.Getter @lombok.Setter
    private BlockStep haltedBranch;

    @Override
    public void execute() throws Exception {
        if (haltedBranch != null) {
            BlockStep branch = haltedBranch;
            haltedBranch = null;
            logDebug("resuming suspended branch");
            runBranch(branch);
            return;
        }

        for (IfData.Condition condition : getConfig().getConditions()) {
            Object resolved = resolveExpression(condition.getCondition());
            if (isTrue(resolved)) {
                logDebug("condition matched: %s", condition.getCondition());
                executeBlock(condition.getThenBlock());
                return;
            }
        }
        BlockData elseBlock = getConfig().getElseBlock();
        if (elseBlock != null) {
            logDebug("no condition matched, executing elseBlock");
            executeBlock(elseBlock);
        } else {
            logDebug("no condition matched and no elseBlock — skipping");
        }
    }

    private void executeBlock(BlockData blockData) throws Exception {
        if (blockData == null) return;
        BlockStep block = new BlockStep();
        block.init(blockData, getContainer(), getWorkflowContext());
        // The block borrows the if's container as parent scope, so without this
        // record which branch ran would be unrecoverable.
        getChildInstances().add(block);
        runBranch(block);
    }

    /** Runs (or re-enters) the selected branch and folds its effects into the if. */
    private void runBranch(BlockStep block) throws Exception {
        try {
            block.execute();
        } catch (HaltException halt) {
            haltedBranch = block;
            throw halt;
        }
        block.getVariableScope().getVariablesMap().forEach((name, variable) ->
                getVariableScope().assignValueToParentScope(name, variable.getValue(), null));
        setResult(block.getResult());
    }

    private boolean isTrue(Object value) {
        if (value instanceof Boolean b) return b;
        if (value instanceof String s) return "true".equalsIgnoreCase(s.trim());
        return false;
    }
}
