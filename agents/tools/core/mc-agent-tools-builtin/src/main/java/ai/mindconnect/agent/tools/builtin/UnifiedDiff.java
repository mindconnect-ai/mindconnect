package ai.mindconnect.agent.tools.builtin;

import java.util.ArrayList;
import java.util.List;

/**
 * The unified diff a file change is shown as: to the model after {@code file_edit} changed a file,
 * and to the person who approves a change before it is made. Line endings are the caller's to
 * align; lines are compared as they are.
 */
public final class UnifiedDiff {

    /** Lines of context around a change in the diff. */
    private static final int CONTEXT = 3;
    /** Above this many lines the diff is not computed line by line; it says how long the texts are instead. */
    private static final int MAX_DIFF_LINES = 4_000;

    private UnifiedDiff() {
    }

    /**
     * A unified diff of {@code before} → {@code after}, hunks with
     * {@link #CONTEXT} lines around each change. Line-based LCS; a file too
     * long for that gets a one-line summary instead.
     */
    public static String between(String name, String before, String after) {
        List<String> a = lines(before);
        List<String> b = lines(after);
        if (a.size() > MAX_DIFF_LINES || b.size() > MAX_DIFF_LINES) {
            return "--- " + name + "\n+++ " + name + "\n(file too long for a diff: "
                    + a.size() + " → " + b.size() + " lines)";
        }
        // ops: for each step, 'k' keep a[i]/b[j], 'd' delete a[i], 'i' insert b[j]
        int n = a.size(), m = b.size();
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = a.get(i).equals(b.get(j)) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        List<char[]> ops = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        int i = 0, j = 0;
        while (i < n || j < m) {
            if (i < n && j < m && a.get(i).equals(b.get(j))) {
                ops.add(new char[]{'k'}); texts.add(a.get(i)); i++; j++;
            } else if (i < n && (j >= m || lcs[i + 1][j] >= lcs[i][j + 1])) {
                // Deletions before insertions, the way diff prints a change.
                ops.add(new char[]{'d'}); texts.add(a.get(i)); i++;
            } else {
                ops.add(new char[]{'i'}); texts.add(b.get(j)); j++;
            }
        }
        StringBuilder out = new StringBuilder("--- ").append(name).append("\n+++ ").append(name).append('\n');
        int pos = 0;
        int aLine = 1, bLine = 1; // 1-based line counters at position pos
        while (pos < ops.size()) {
            while (pos < ops.size() && ops.get(pos)[0] == 'k') { pos++; aLine++; bLine++; }
            if (pos >= ops.size()) break;
            int start = Math.max(0, pos - CONTEXT);
            // hunk end: last change such that the gap of keeps between changes is <= 2*CONTEXT
            int end = pos;
            int scan = pos;
            while (scan < ops.size()) {
                if (ops.get(scan)[0] != 'k') { end = scan; scan++; continue; }
                int gap = 0;
                while (scan < ops.size() && ops.get(scan)[0] == 'k') { gap++; scan++; }
                if (gap > 2 * CONTEXT || scan >= ops.size()) break;
            }
            int hunkEnd = Math.min(ops.size(), end + 1 + CONTEXT);
            int aStart = aLine - (pos - start), bStart = bLine - (pos - start);
            int aCount = 0, bCount = 0;
            StringBuilder body = new StringBuilder();
            for (int k = start; k < hunkEnd; k++) {
                char op = ops.get(k)[0];
                String t = texts.get(k);
                switch (op) {
                    case 'k' -> { body.append(' ').append(t).append('\n'); aCount++; bCount++; }
                    case 'd' -> { body.append('-').append(t).append('\n'); aCount++; }
                    default -> { body.append('+').append(t).append('\n'); bCount++; }
                }
            }
            out.append("@@ -").append(aStart).append(',').append(aCount)
                    .append(" +").append(bStart).append(',').append(bCount).append(" @@\n").append(body);
            for (int k = pos; k < hunkEnd; k++) {
                char op = ops.get(k)[0];
                if (op != 'i') aLine++;
                if (op != 'd') bLine++;
            }
            pos = hunkEnd;
        }
        return out.toString().stripTrailing();
    }

    /** The text's lines, without their line breaks; a last line break opens no empty line. */
    static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        if (text.isEmpty()) return out;
        for (String line : text.split("\n", -1)) out.add(line);
        if (text.endsWith("\n")) out.remove(out.size() - 1);
        return out;
    }
}
