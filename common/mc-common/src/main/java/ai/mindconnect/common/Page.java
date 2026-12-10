package ai.mindconnect.common;

import java.util.List;

/**
 * One page of a list. Pages count from 0, as {@link PageRequest} does; a screen that numbers them from
 * 1 adds the 1 where it shows them.
 */
public record Page<T>(List<T> items, int page, int size, long total) {

    public Page {
        if (page < 0) {
            throw new IllegalArgumentException("Page must be >= 0, was " + page);
        }
    }

    public int totalPages() {
        return size == 0 ? 0 : (int) Math.ceil((double) total / size);
    }

    public boolean hasNext() { return page + 1 < totalPages(); }
    public boolean hasPrev() { return page > 0; }

    /**
     * The page {@code page} of {@code all}, counted from 0; past the last it holds nothing.
     *
     * @throws IllegalArgumentException for a negative page
     */
    public static <T> Page<T> of(List<T> all, int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("Page must be >= 0, was " + page);
        }
        int from  = (int) Math.min((long) page * size, all.size());
        int to    = Math.min(from + size, all.size());
        return new Page<>(all.subList(from, to), page, size, all.size());
    }
}
