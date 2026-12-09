package ai.mindconnect.vectorstore.tools;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ai.mindconnect.agent.session.port.out.TokenCounter;

/**
 * Chunks of at most {@code maxTokens} tokens, each beginning with the last {@code overlapTokens} of the
 * one before — by default 800 and 400, OpenAI's vector-store defaults — counted with a
 * {@link TokenCounter}: the runtime's tokenizer, or {@link TokenCounter#ESTIMATE}. Unless set, the overlap
 * is half the maximum, whatever the maximum is set to.
 *
 * <p>A chunk ends where a paragraph, a sentence or a word ends. The text is cut into paragraphs (at blank
 * lines); a paragraph too long for a chunk into sentences, a sentence too long into words, and only a word
 * longer than a chunk is cut inside. These pieces are packed into chunks in order, as many as fit, each
 * joined to the one before by a line break where a line break was between them, else by a blank. The
 * next chunk starts with the trailing pieces of the last one, as many as fit into the overlap.
 *
 * <p>The maximum is approximate: a chunk counts as the sum of its pieces' counts, and a real tokenizer
 * may count the joined text, separators included, a few tokens higher.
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

    private static final Pattern PARAGRAPH = Pattern.compile("\\n\\s*\\n");
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?])\\s+");
    private static final Pattern WORD = Pattern.compile("\\s+");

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
        if (overlapTokens != null && overlapTokens >= maxTokens) {
            throw new IllegalArgumentException("overlapTokens (" + overlapTokens + ") must be less than maxTokens ("
                    + maxTokens + ")");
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

    /** At most {@code overlapTokens} tokens of the chunk before, less than the maximum. */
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
     * The counter's class, the maximum and the overlap: whatever changes the chunks of a text. A counter
     * given as a lambda is named by the class that defines it, which stays the same from run to run.
     */
    @Override
    public String version() {
        String type = counter.getClass().getName();
        int lambda = type.indexOf("$$Lambda");
        return "DefaultChunker:" + (lambda < 0 ? type : type.substring(0, lambda)) + ":" + maxTokens + ":"
                + overlapTokens();
    }

    @Override
    public List<String> chunk(String text) {
        int overlap = overlapTokens();
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> chunks = new ArrayList<>();
        Deque<Piece> chunkPieces = new ArrayDeque<>();
        int tokens = 0;
        for (Piece piece : pieces(text)) {
            if (!chunkPieces.isEmpty() && tokens + piece.tokens() > maxTokens) {
                chunks.add(joined(chunkPieces));
                tokens = keepOverlap(chunkPieces, piece.tokens(), overlap);
            }
            chunkPieces.addLast(piece);
            tokens += piece.tokens();
        }
        chunks.add(joined(chunkPieces));
        return chunks;
    }

    /**
     * Leaves in {@code chunkPieces} its trailing pieces that fit into the overlap and, with {@code next}, into a
     * chunk; returns their tokens.
     */
    private int keepOverlap(Deque<Piece> chunkPieces, int next, int overlap) {
        Deque<Piece> kept = new ArrayDeque<>();
        int tokens = 0;
        while (!chunkPieces.isEmpty() && tokens + chunkPieces.peekLast().tokens() <= overlap
                && tokens + chunkPieces.peekLast().tokens() + next <= maxTokens) {
            Piece last = chunkPieces.removeLast();
            kept.addFirst(last);
            tokens += last.tokens();
        }
        chunkPieces.clear();
        chunkPieces.addAll(kept);
        return tokens;
    }

    /** The text as pieces no longer than a chunk: paragraphs, else their sentences, else their words. */
    private List<Piece> pieces(String text) {
        List<Piece> pieces = new ArrayList<>();
        for (String paragraph : PARAGRAPH.split(text.strip())) {
            String stripped = paragraph.strip();
            if (!stripped.isEmpty()) {
                split(stripped, 0, "\n\n", pieces);
            }
        }
        return pieces;
    }

    /**
     * Adds {@code text} as one piece where it fits into a chunk, else its parts one level finer: sentences,
     * words, then cuts inside the word. {@code separator} joins the first piece to the one before; each
     * further part is joined by a line break where it was split at one, else by a blank.
     */
    private void split(String text, int level, String separator, List<Piece> into) {
        int tokens = counter.count(text);
        if (tokens <= maxTokens) {
            into.add(new Piece(text, tokens, separator));
        } else if (level < 2) {
            Matcher boundary = (level == 0 ? SENTENCE : WORD).matcher(text);
            int start = 0;
            String joint = separator;
            while (boundary.find()) {
                if (boundary.start() > start) {
                    split(text.substring(start, boundary.start()), level + 1, joint, into);
                }
                joint = boundary.group().indexOf('\n') >= 0 ? "\n" : " ";
                start = boundary.end();
            }
            split(text.substring(start), level + 1, joint, into);
        } else {
            cut(text, separator, into);
        }
    }

    /** A word longer than a chunk, in pieces of the longest prefixes that fit. */
    private void cut(String word, String separator, List<Piece> into) {
        String rest = word;
        String joint = separator;
        while (!rest.isEmpty()) {
            int end = rest.length();
            int tokens = counter.count(rest);
            while (tokens > maxTokens && end > 1) {
                // Proportionally shorter, at least by one character, until the prefix fits.
                end = Math.min(end - 1, (int) ((long) end * maxTokens / tokens));
                end = Math.max(end, 1);
                tokens = counter.count(rest.substring(0, end));
            }
            into.add(new Piece(rest.substring(0, end), tokens, joint));
            rest = rest.substring(end);
            joint = "";
        }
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

    @Override
    public String toString() {
        return version();
    }

    /** A paragraph, sentence, word or part of a word, its tokens, and what joins it to the piece before. */
    private record Piece(String text, int tokens, String separator) {
    }
}
