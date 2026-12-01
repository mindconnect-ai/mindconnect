package ai.mindconnect.agent.registry.domain;

/**
 * What an import does when the installation already has something of that
 * name.
 *
 * <p>The person importing says, per import, because both answers are right
 * depending on the case.
 */
public enum ImportMode {

    /**
     * Keep what is here. An existing name is reported as
     * {@link ImportStatus#SKIPPED} and the rest of the package still installs
     * — the default, because it cannot destroy anything.
     */
    SKIP_EXISTING,

    /**
     * Replace what is here, keeping the local entity's id and version so that
     * everything pointing at it keeps working.
     */
    OVERWRITE
}
