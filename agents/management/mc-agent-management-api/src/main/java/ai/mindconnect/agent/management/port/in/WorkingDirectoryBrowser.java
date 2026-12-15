package ai.mindconnect.agent.management.port.in;

import java.nio.file.Path;

import ai.mindconnect.agent.management.domain.WorkingDirectoryListing;

/**
 * The directories the scope's user may pick a chat's working directories from, one level at a time, as the
 * installation lets them: under the root the operator chose — the user's own on a per-user root — or anywhere
 * where it is unrestricted. Hidden directories are not shown.
 */
public interface WorkingDirectoryBrowser {

    /** Whether the user may choose a chat's directories at all; where not, listing and creating are refused too. */
    boolean allowsChoice();

    /**
     * The sub-directories of {@code path} — of the root when {@code path} is {@code null} or blank.
     *
     * @throws IllegalArgumentException where choosing is switched off, or for a path that is no directory or lies
     *                                  outside the root
     */
    WorkingDirectoryListing list(String path);

    /**
     * Creates {@code name} inside {@code parent} — the root when {@code parent} is {@code null} — and answers the
     * new directory; one already there is answered as it is.
     *
     * @throws IllegalArgumentException where choosing is switched off, for a parent outside the root, or for a
     *                                  name that is not one plain, visible segment
     */
    Path create(String parent, String name);
}
