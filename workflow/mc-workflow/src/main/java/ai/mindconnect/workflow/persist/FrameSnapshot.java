package ai.mindconnect.workflow.persist;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One suspended container on the path from the workflow down to the halt. The
 * chain of these is the resume point, not the whole execution: steps that
 * already ran must not be replayed. Plain data, because the live instances
 * hang off script engines and listeners that do not belong on disk.
 */
@Data
public class FrameSnapshot {

    /** How to find (or rebuild) the definition this frame was executing. */
    public enum Kind {
        /** The workflow itself. */
        ROOT,
        /** A step in the parent container's step list, at {@link #index}. */
        STEP,
        /** One iteration of a for-each; {@link #index} is the iteration number. */
        FOREACH_ITERATION,
        /** The then-block of the parent if's condition {@link #index}. */
        IF_THEN,
        /** The parent if's else-block. */
        IF_ELSE
    }

    private Kind kind;

    /** Meaning depends on {@link #kind}; -1 when it carries none. */
    private int index = -1;

    /** The step's name — carried for diagnostics, and to catch a mismatched restore. */
    private String stepName;

    /** Where the container would carry on. */
    private int nextStepIndex;
    private int currentStepIndex;

    private Object result;

    /**
     * The variables declared <em>directly</em> in this frame's scope. Parent
     * scopes are the frames above; rebuilding the chain rebuilds the lookup.
     */
    private Map<String, Object> variables = new LinkedHashMap<>();

    /** For-each only: iterations already finished, and what they produced. */
    private int currentRunIndex;
    private List<Object> resultList = new ArrayList<>();

    /** The suspended container below this one; a halt stops one line of execution, so this is a chain, not a tree. */
    private FrameSnapshot haltedChild;
}
