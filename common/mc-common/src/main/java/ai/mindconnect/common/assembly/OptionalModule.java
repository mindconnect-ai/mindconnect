package ai.mindconnect.common.assembly;

/**
 * A module a builder declares as optional: present only when the program adds it. A builder
 * method that needs it asks {@link #require} first, so a missing module fails that call at once
 * with the artifact to add, not with a {@code NoClassDefFoundError} somewhere later, when the
 * class is first touched.
 *
 * @param artifact the module as the program adds it, {@code groupId:artifactId}
 * @param probe    the name of a class the module brings, looked up without initialising it
 */
public record OptionalModule(String artifact, String probe) {

    /** One of our modules, {@code ai.mindconnect:artifactId}. */
    public static OptionalModule ours(String artifactId, String probe) {
        return new OptionalModule("ai.mindconnect:" + artifactId, probe);
    }

    /** Whether the module is on the class path. */
    public boolean isPresent() {
        try {
            Class.forName(probe, false, OptionalModule.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /**
     * Fails unless the module is there.
     *
     * @param usedBy the builder call that needs it, named in the message
     * @throws IllegalStateException naming the artifact to add
     */
    public void require(String usedBy) {
        if (!isPresent()) {
            throw new IllegalStateException(usedBy + " needs the module " + artifact
                    + " on the class path; add it as a dependency");
        }
    }
}
