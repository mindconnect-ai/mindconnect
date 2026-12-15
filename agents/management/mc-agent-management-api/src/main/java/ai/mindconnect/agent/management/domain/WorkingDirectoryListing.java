package ai.mindconnect.agent.management.domain;

import java.util.List;

/**
 * One level of the tree of directories a user may pick a working directory from, as a picker shows it.
 *
 * @param root      where browsing starts and may not leave ({@code null} when unrestricted)
 * @param current   the directory listed, absolute
 * @param parent    its parent, or {@code null} at the root
 * @param subdirs   the sub-directories, absolute, sorted
 * @param truncated whether more than {@link #MAX_ENTRIES} were there and were cut off
 */
public record WorkingDirectoryListing(String root, String current, String parent, List<String> subdirs,
                                      boolean truncated) {

    /** More sub-directories than this are cut off — a picker, not a file manager. */
    public static final int MAX_ENTRIES = 200;
}
