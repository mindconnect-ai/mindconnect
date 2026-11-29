package ai.mindconnect.common.assembly;

import java.util.List;

/**
 * What a builder made and its result holds, closed together: last made first, so that
 * nothing is closed before what still uses it, and each even when an earlier one failed,
 * so that one broken resource does not leave the others open. The first failure is thrown,
 * the others are added to it.
 */
public final class CloseableGroup implements AutoCloseable {

    private final String what;
    private final List<AutoCloseable> member;

    /**
     * @param what   what the group belongs to, for the message of a failed close
     * @param member the resources in the order they were made
     */
    public CloseableGroup(String what, List<? extends AutoCloseable> member) {
        this.what = what;
        this.member = List.copyOf(member);
    }

    @Override
    public void close() {
        RuntimeException failure = null;
        for (int i = member.size() - 1; i >= 0; i--) {
            try {
                member.get(i).close();
            } catch (Exception e) {
                if (failure == null) {
                    failure = new IllegalStateException("Closing " + what + " failed", e);
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) throw failure;
    }
}
