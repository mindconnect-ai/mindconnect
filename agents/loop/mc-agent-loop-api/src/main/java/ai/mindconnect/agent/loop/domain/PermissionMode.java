package ai.mindconnect.agent.loop.domain;

/**
 * What holds for a tool where no {@link PermissionRule} decides.
 *
 * <p>May grow in a minor release: a new constant may join. A {@code switch} over it outside this SDK
 * should have a {@code default} branch, so code compiled against this version keeps working.
 */
public enum PermissionMode {

    /** The tool decides: one that says it changes things asks, every other runs. */
    DEFAULT,

    /** Every tool runs unasked, the changing ones included. */
    ALLOW,

    /** Every tool asks; an approval for the session counts. */
    ASK,

    /** No tool is offered that no rule allows. */
    DENY
}
