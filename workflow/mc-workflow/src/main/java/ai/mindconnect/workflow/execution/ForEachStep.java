package ai.mindconnect.workflow.execution;

import ai.mindconnect.workflow.domain.BlockData;
import ai.mindconnect.workflow.domain.ForEachData;

import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

/**
 * Iterates over a list variable and executes the child steps for each element.
 * Supports sequential and parallel execution modes.
 */
public class ForEachStep extends BaseStepContainerInstance<ForEachData> {

    /** Iterations already finished — equally, the index of the one in flight. */
    @lombok.Getter @lombok.Setter
    private int currentRunIndex = 0;

    private Object currentRunVarValue;

    /** Results of the finished iterations. Part of the resume state. */
    @lombok.Getter @lombok.Setter
    private List<Object> resultList = new ArrayList<>();

    /** The iteration that suspended, if any. Re-entered rather than re-run. */
    @lombok.Getter @lombok.Setter
    private BlockStep haltedBlock;

    /** Rebuilds one iteration's block exactly as the loop would, so a restored iteration has its old shape. */
    public BlockStep rebuildIterationBlock(int index, Object item) {
        int saved = currentRunIndex;
        currentRunIndex = index;
        try {
            return createBlock(item);
        } finally {
            currentRunIndex = saved;
        }
    }

    @Override
    public void execute() throws Exception {
        Iterable<?> iterable = resolveIterable();

        if (getConfig().isParallel()) {
            executeParallel(iterable);
        } else {
            executeSequential(iterable);
        }

        applyJoinStrategy();
    }

    private Iterable<?> resolveIterable() {
        String loopOver = getConfig().getLoopOver();
        Object value;

        ExpressionResolver resolver = getExpressionResolver();
        if (resolver != null && resolver.containsExpression(loopOver)) {
            value = evalExpression(loopOver);
        } else {
            VariableScope.Variable v = getVariableScope().getVariable(loopOver);
            value = v != null ? v.getValue() : null;
            if (value instanceof String text && getWorkflowContext().getJsonMapper() != null) {
                value = getWorkflowContext().getJsonMapper().parseList(text, Map.class);
            }
        }

        if (value instanceof Iterable<?> it) return it;
        throw new IllegalStateException(
                "for_each '" + getConfig().getName() + "': loop_over='" + loopOver
                + "' is not iterable — actual type: "
                + (value == null ? "null" : value.getClass().getName()));
    }

    /**
     * On a resume, skips the finished iterations and re-enters the suspended one,
     * so the side effects of finished iterations are not repeated.
     */
    private void executeSequential(Iterable<?> iterable) throws Exception {
        int index = 0;
        for (Object item : iterable) {
            if (index++ < currentRunIndex) {
                continue; // done in an earlier pass
            }
            BlockStep block;
            if (haltedBlock != null) {
                block = haltedBlock;
                haltedBlock = null;
                logDebug("resuming suspended iteration %d", currentRunIndex);
            } else {
                block = createBlock(item);
            }
            try {
                block.execute();
            } catch (HaltException halt) {
                haltedBlock = block;
                throw halt;
            }
            resultList.add(block.getResult());
            currentRunIndex++;
        }
    }

    /** Each iteration on a thread of its own, handed what the run's thread carries ({@link ThreadHandOver}). */
    private void executeParallel(Iterable<?> iterable) throws Exception {
        ExecutorService executor = Executors.newCachedThreadPool();
        List<Future<BlockStep>> futures = new ArrayList<>();
        ThreadHandOver handOver = Optional.ofNullable(getWorkflowContext().getAttribute(ThreadHandOver.class))
                .orElse(ThreadHandOver.NONE);

        try {
            for (Object item : iterable) {
                BlockStep block = createBlock(item);
                FutureTask<BlockStep> iteration = new FutureTask<>(() -> {
                    block.execute();
                    return block;
                });
                executor.execute(handOver.carry(iteration));
                futures.add(iteration);
                currentRunIndex++;
            }
        } finally {
            executor.shutdown();
        }

        List<Throwable> errors = new ArrayList<>();
        for (Future<BlockStep> future : futures) {
            try {
                resultList.add(future.get().getResult());
            } catch (ExecutionException ex) {
                errors.add(ex.getCause());
            }
        }
        // Parallel branches cannot share one resume pointer, so a halt inside one is refused.
        for (Throwable error : errors) {
            if (error instanceof HaltException) {
                throw new IllegalStateException(
                        "for_each '" + getConfig().getName() + "': a halt inside a parallel "
                        + "for-each cannot be resumed. Set parallel=false to suspend in a loop.");
            }
        }
        if (!errors.isEmpty()) {
            throw new MultipleExceptionsException(errors);
        }
    }

    private BlockStep createBlock(Object item) {
        currentRunVarValue = item;
        BlockData blockData = new BlockData();
        blockData.setName(getConfig().getName() + "_" + currentRunIndex);
        blockData.setResultFrom(getConfig().getResultFrom());
        blockData.setSteps(new ArrayList<>(getConfig().getSteps()));

        BlockStep block = new BlockStep();
        block.init(blockData, this, getWorkflowContext());
        block.getVariableScope().assignValue(getConfig().getRunVar(), item, null);
        block.getVariableScope().assignValue(getConfig().getIndexVar(), currentRunIndex, null);
        getStepInstances().add(block);
        return block;
    }

    private void applyJoinStrategy() {
        if (getConfig().isJoinResults()) {
            String delimiter = Objects.toString(getConfig().getJoinDelimiter(), "");
            setResult(resultList.stream()
                    .map(String::valueOf)
                    .collect(Collectors.joining(delimiter)));
        } else {
            setResult(resultList);
        }
    }
}
