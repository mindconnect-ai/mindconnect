package ai.mindconnect.vectorstore.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.vectorstore.port.out.TextChunker;

/**
 * Chunks of at most {@code maxTokens} tokens, each beginning with the last {@code overlapTokens} of the
 * one before — by default 800 and 400, OpenAI's vector-store defaults — counted with a
 * {@link TokenCounter}: the runtime's tokenizer, or {@link TokenCounter#ESTIMATE}. Unless set, the overlap
 * is half the maximum, whatever the maximum is set to. The order the two are set in does not matter: an
 * overlap set to the maximum or more is refused when the chunker is used ({@link #chunk}, {@link #version}).
 *
 * <p>A chunk ends where a paragraph, a sentence, a line or a word ends. The text is cut into paragraphs
 * (at blank lines); a paragraph too long for a chunk into sentences (after {@code . ! ?} and a blank, or
 * after {@code 。 ！ ？ ．}), a sentence too long into lines, a line too long into words, and only a word
 * longer than a chunk is cut inside — never inside a character that takes two {@code char}s. These pieces
 * are packed into chunks in order, as many as fit, each joined to the one before by what was between
 * them: a line break where there was one, a blank where there was space, nothing after {@code 。}. The
 * next chunk starts with the trailing pieces of the last one, as many as fit into the overlap.
 *
 * <p>Whether pieces fit is first judged by the sum of their counts; where that sum exceeds the limit,
 * the joined text is counted, since a tokenizer — the estimate above all — counts many short pieces
 * higher one by one than together. The maximum is approximate where the sum is under it: a real
 * tokenizer may count the joined text, separators included, a few tokens higher.
 *
 * <pre>{@code
 * TextChunker chunker = DefaultChunker.of(counter).withMaxTokens(60).withOverlapTokens(0);
 * }</pre>
 */
public final class DefaultChunker implements TextChunker {

    /** OpenAI's default {@code max_chunk_size_tokens}. */
    public static final int DEFAULT_MAX_TOKENS = 800;
    /** OpenAI's default {@code chunk_overlap_tokens}: half the maximum. */
    public static final int DEFAULT_OVERLAP_TOKENS = 400;

    /** How many characters a token takes at most, as a word is cut: the window counted, widened where it fits. */
    private static final int CHARS_PER_TOKEN = 8;

    private static final Pattern PARAGRAPH = Pattern.compile("\\n\\s*\\n");
    /** Paragraph → sentences → lines → words; a word is cut. */
    private static final List<Pattern> LEVELS = List.of(
            Pattern.compile("(?<=[.!?])\\s+|(?<=[。！？．])\\s*"),
            Pattern.compile("\\s*\\n\\s*"),
            Pattern.compile("\\s+"));

    private final TokenCounter counter;
    private final int maxTokens;
    /** {@code null}: half of {@link #maxTokens}. */
    private final Integer overlapTokens;

    private DefaultChunker(TokenCounter counter, int maxTokens, Integer overlapTokens) {
        this.counter = Objects.requireNonNull(counter, "counter");
        if (maxTokens < 1) {
            throw new IllegalArgumentException("maxTokens must be at least 1: " + maxTokens);
        }
        if (overlapTokens != null && overlapTokens < 0) {
            throw new IllegalArgumentException("overlapTokens must not be negative: " + overlapTokens);
        }
        this.maxTokens = maxTokens;
        this.overlapTokens = overlapTokens;
    }

    /** 800-token chunks overlapping by 400, counted by {@code counter}. */
    public static DefaultChunker of(TokenCounter counter) {
        return new DefaultChunker(counter, DEFAULT_MAX_TOKENS, null);
    }

    /** At most {@code maxTokens} tokens a chunk, at least 1; an overlap not set becomes half of it. */
    public DefaultChunker withMaxTokens(int maxTokens) {
        return new DefaultChunker(counter, maxTokens, overlapTokens);
    }

    /**
     * At most {@code overlapTokens} tokens of the chunk before, not negative; less than the maximum,
     * checked when the chunker is used, so that it may be set before or after the maximum.
     */
    public DefaultChunker withOverlapTokens(int overlapTokens) {
        return new DefaultChunker(counter, maxTokens, overlapTokens);
    }

    public TokenCounter counter() {
        return counter;
    }

    public int maxTokens() {
        return maxTokens;
    }

    /** The overlap set, else half the maximum. */
    public int overlapTokens() {
        return overlapTokens != null ? overlapTokens : maxTokens / 2;
    }

    /**
     * The counter's {@link TokenCounter#name() name}, the maximum and the overlap: whatever changes the
     * chunks of a text.
     *
     * @throws IllegalStateException if the overlap set is not less than the maximum
     */
    @Override
    public String version() {
        requireOverlapBelowMaximum();
        return describe();
    }

    /** @throws IllegalStateException if the overlap set is not less than the maximum */
    @Override
    public List<String> chunk(String text) {
        requireOverlapBelowMaximum();
        if (text == null || text.isBlank()) {
            return List.of();
        }
        int overlap = overlapTokens();
        List<String> chunks = new ArrayList<>();
        Deque<Piece> chunkPieces = new ArrayDeque<>();
        int tokens = 0;
        for (Piece piece : pieces(text)) {
            int together = tokens + piece.tokens();
            if (!chunkPieces.isEmpty() && together > maxTokens) {
                together = countJoined(chunkPieces, piece);
                if (together > maxTokens) {
                    chunks.add(joined(chunkPieces));
                    together = keepOverlap(chunkPieces, piece.tokens(), overlap) + piece.tokens();
                }
            }
            chunkPieces.addLast(piece);
            tokens = together;
        }
        chunks.add(joined(chunkPieces));
        return chunks;
    }

    private void requireOverlapBelowMaximum() {
        if (overlapTokens != null && overlapTokens >= maxTokens) {
            throw new IllegalStateException("overlapTokens (" + overlapTokens + ") must be less than maxTokens ("
                    + maxTokens + ")");
        }
    }

    /**
     * Leaves in {@code chunkPieces} its trailing pieces that fit into the overlap and, with {@code next}, into a
     * chunk; returns their tokens.
     */
    private int keepOverlap(Deque<Piece> chunkPieces, int next, int overlap) {
        if (overlap == 0) {
            chunkPieces.clear();
            return 0;
        }
        Deque<Piece> kept = new ArrayDeque<>();
        int tokens = 0;
        while (!chunkPieces.isEmpty()) {
            Piece last = chunkPieces.peekLast();
            int together = tokens + last.tokens();
            if (together > overlap || together + next > maxTokens) {
                kept.addFirst(last);
                together = counter.count(joined(kept));
                kept.removeFirst();
                if (together > overlap || together + next > maxTokens) {
                    break;
                }
            }
            kept.addFirst(chunkPieces.removeLast());
            tokens = together;
        }
        chunkPieces.clear();
        chunkPieces.addAll(kept);
        return tokens;
    }

    /** The tokens of {@code pieces} joined, with {@code next} after them. */
    private int countJoined(Deque<Piece> pieces, Piece next) {
        pieces.addLast(next);
        try {
            return counter.count(joined(pieces));
        } finally {
            pieces.removeLast();
        }
    }

    /** The text as pieces no longer than a chunk: paragraphs, else their sentences, lines, words. */
    private List<Piece> pieces(String text) {
        List<Piece> pieces = new ArrayList<>();
        for (String paragraph : PARAGRAPH.split(text.strip())) {
            String stripped = paragraph.strip();
            if (!stripped.isEmpty()) {
                split(stripped, counter.count(stripped), 0, "\n\n", pieces);
            }
        }
        return pieces;
    }

    /**
     * Adds {@code text} of {@code tokens} as one piece where it fits into a chunk, else its parts at the
     * {@code level}'s boundaries — or, where it has none, at the next level's — then cuts inside the word.
     * {@code separator} joins the first piece to the one before; each further part is joined by what was
     * between them: a line break, a blank, or nothing.
     */
    private void split(String text, int tokens, int level, String separator, List<Piece> into) {
        if (tokens <= maxTokens) {
            into.add(new Piece(text, tokens, separator));
            return;
        }
        if (level >= LEVELS.size()) {
            cut(text, separator, into);
            return;
        }
        Matcher boundary = LEVELS.get(level).matcher(text);
        int start = 0;
        String joint = separator;
        boolean parted = false;
        while (boundary.find()) {
            if (boundary.start() > start && boundary.end() < text.length()) {
                String part = text.substring(start, boundary.start());
                split(part, counter.count(part), level + 1, joint, into);
                joint = joint(boundary.group());
                start = boundary.end();
                parted = true;
            }
        }
        if (!parted) {
            split(text, tokens, level + 1, separator, into);
            return;
        }
        String rest = text.substring(start);
        split(rest, counter.count(rest), level + 1, joint, into);
    }

    private static String joint(String between) {
        if (between.isEmpty()) {
            return "";
        }
        return between.indexOf('\n') >= 0 ? "\n" : " ";
    }

    /**
     * A word longer than a chunk, in pieces of the longest prefixes that fit. Each prefix is found in a
     * window of the rest, not the whole of it: {@link #CHARS_PER_TOKEN} characters a token, widened while
     * it fits, then shortened in proportion until it does — so a long text without a blank costs no more
     * than counting it a few times over.
     */
    private void cut(String word, String separator, List<Piece> into) {
        String joint = separator;
        int start = 0;
        while (start < word.length()) {
            long window = (long) maxTokens * CHARS_PER_TOKEN;
            int end = end(word, start, start + window);
            int tokens = counter.count(word.substring(start, end));
            while (tokens <= maxTokens && end < word.length()) {
                window *= 2;
                end = end(word, start, start + window);
                tokens = counter.count(word.substring(start, end));
            }
            while (tokens > maxTokens && end - start > 1) {
                // Proportionally shorter, at least by one character, until the prefix fits.
                long shorter = Math.min(end - 1L, start + (long) (end - start) * maxTokens / tokens);
                int next = end(word, start, Math.max(shorter, start + 1L));
                if (next >= end) {
                    break;      // one character that takes two chars: kept whole
                }
                end = next;
                tokens = counter.count(word.substring(start, end));
            }
            into.add(new Piece(word.substring(start, end), tokens, joint));
            start = end;
            joint = "";
        }
    }

    /**
     * {@code end}, at most the word's length, where it would part the two chars of one character moved
     * back before it — or past it, where it is the first.
     */
    private static int end(String word, int start, long end) {
        int at = (int) Math.min(word.length(), end);
        if (at < word.length() && Character.isHighSurrogate(word.charAt(at - 1))) {
            return at - 1 > start ? at - 1 : at + 1;
        }
        return at;
    }

    private static String joined(Deque<Piece> pieces) {
        StringBuilder text = new StringBuilder();
        for (Piece piece : pieces) {
            if (!text.isEmpty()) {
                text.append(piece.separator());
            }
            text.append(piece.text());
        }
        return text.toString();
    }

    private String describe() {
        return "DefaultChunker:" + counter.name() + ":" + maxTokens + ":" + overlapTokens();
    }

    @Override
    public String toString() {
        return describe();
    }

    /** A paragraph, sentence, line, word or part of a word, its tokens, and what joins it to the piece before. */
    private record Piece(String text, int tokens, String separator) {
    }
}
