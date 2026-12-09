package ai.mindconnect.vectorstore.tools;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import ai.mindconnect.agent.session.port.out.TokenCounter;

/**
 * Chunks of at most {@code maxTokens} tokens, each beginning with the last {@code overlapTokens} of the
 * one before — by default 800 and 400, OpenAI's vector-store defaults — counted with a
 * {@link TokenCounter}: the runtime's tokenizer, or {@link TokenCounter#ESTIMATE}.
 *
 * <p>A chunk ends where a paragraph, a sentence or a word ends. The text is cut into paragraphs (at blank
 * lines); a paragraph too long for a chunk into sentences, a sentence too long into words, and only a word
 * longer than a chunk is cut inside. These pieces are packed into chunks in order, as many as fit; a chunk
 * counts as the sum of its pieces' counts. The next chunk starts with the trailing pieces of the last one,
 * as many as fit into the overlap.
 *
 * <pre>{@code
 * TextChunker chunker = DefaultChunker.of(counter).withMaxTokens(60).withOverlapTokens(0);
 * }</pre>
 *
 * @param counter       counts a piece's tokens
 * @param maxTokens     the most tokens a chunk has, at least 1
 * @param overlapTokens the most tokens a chunk repeats of the one before, less than {@code maxTokens}
 */
public record DefaultChunker(TokenCounter counter, int maxTokens, int overlapTokens) implements TextChunker {

    /** OpenAI's default {@code max_chunk_size_tokens}. */
    public static final int DEFAULT_MAX_TOKENS = 800;
    /** OpenAI's default {@code chunk_overlap_tokens}. */
    public static final int DEFAULT_OVERLAP_TOKENS = 400;

    private static final Pattern PARAGRAPH = Pattern.compile("\\n\\s*\\n");
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?])\\s+");
    private static final Pattern WORD = Pattern.compile("\\s+");

    /** Checks the ranges; whether the overlap is less than the maximum is checked by {@link #chunk}. */
    public DefaultChunker {
        Objects.requireNonNull(counter, "counter");
        if (maxTokens < 1) {
            throw new IllegalArgumentException("maxTokens must be at least 1: " + maxTokens);
        }
        if (overlapTokens < 0) {
            throw new IllegalArgumentException("overlapTokens must not be negative: " + overlapTokens);
        }
    }

    /** 800-token chunks overlapping by 400, counted by {@code counter}. */
    public static DefaultChunker of(TokenCounter counter) {
        return new DefaultChunker(counter, DEFAULT_MAX_TOKENS, DEFAULT_OVERLAP_TOKENS);
    }

    public DefaultChunker withMaxTokens(int maxTokens) {
        return new DefaultChunker(counter, maxTokens, overlapTokens);
    }

    public DefaultChunker withOverlapTokens(int overlapTokens) {
        return new DefaultChunker(counter, maxTokens, overlapTokens);
    }

    /**
     * @throws IllegalStateException when the overlap is not less than the maximum — checked here, not
     *                               when set, so that the two can be set in either order
     */
    @Override
    public List<String> chunk(String text) {
        if (overlapTokens >= maxTokens) {
            throw new IllegalStateException("overlapTokens (" + overlapTokens + ") must be less than maxTokens ("
                    + maxTokens + ")");
        }
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> chunks = new ArrayList<>();
        Deque<Piece> chunkPieces = new ArrayDeque<>();
        int tokens = 0;
        for (Piece piece : pieces(text)) {
            if (!chunkPieces.isEmpty() && tokens + piece.tokens() > maxTokens) {
                chunks.add(joined(chunkPieces));
                tokens = keepOverlap(chunkPieces, piece.tokens());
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
    private int keepOverlap(Deque<Piece> chunkPieces, int next) {
        Deque<Piece> kept = new ArrayDeque<>();
        int tokens = 0;
        while (!chunkPieces.isEmpty() && tokens + chunkPieces.peekLast().tokens() <= overlapTokens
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
     * words, then cuts inside the word. {@code separator} joins the first piece to the one before.
     */
    private void split(String text, int level, String separator, List<Piece> into) {
        int tokens = counter.count(text);
        if (tokens <= maxTokens) {
            into.add(new Piece(text, tokens, separator));
        } else if (level < 2) {
            String[] parts = (level == 0 ? SENTENCE : WORD).split(text);
            for (int i = 0; i < parts.length; i++) {
                split(parts[i], level + 1, i == 0 ? separator : " ", into);
            }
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

    /** A paragraph, sentence, word or part of a word, its tokens, and what joins it to the piece before. */
    private record Piece(String text, int tokens, String separator) {
    }
}
