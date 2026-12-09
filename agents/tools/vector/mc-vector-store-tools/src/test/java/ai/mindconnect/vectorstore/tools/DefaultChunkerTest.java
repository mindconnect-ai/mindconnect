package ai.mindconnect.vectorstore.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.session.port.out.TokenCounter;

/**
 * Counted in words, so that every count is exact: chunks end where a paragraph, a sentence or a word ends,
 * begin with the end of the one before, and only a word longer than a chunk is cut.
 */
class DefaultChunkerTest {

    private static final TokenCounter WORDS = text -> text.isBlank() ? 0 : text.strip().split("\\s+").length;

    private static DefaultChunker chunker(int maxTokens, int overlapTokens) {
        return DefaultChunker.of(WORDS).withMaxTokens(maxTokens).withOverlapTokens(overlapTokens);
    }

    @Test
    void the_defaults_are_openais() {
        assertThat(DefaultChunker.of(WORDS)).extracting(DefaultChunker::maxTokens, DefaultChunker::overlapTokens)
                .containsExactly(800, 400);
    }

    @Test
    void paragraphs_that_fit_together_share_a_chunk_and_the_next_begins_at_a_paragraph() {
        String text = "One two three.\n\nFour five.\n\n  \n\nSix seven eight nine.";

        assertThat(chunker(5, 0).chunk(text)).containsExactly("One two three.\n\nFour five.", "Six seven eight nine.");
    }

    @Test
    void a_paragraph_too_long_for_a_chunk_is_cut_at_its_sentences() {
        String text = "One two three. Four five six. Seven eight.";

        assertThat(chunker(4, 0).chunk(text)).containsExactly("One two three.", "Four five six.", "Seven eight.");
    }

    @Test
    void a_sentence_too_long_for_a_chunk_is_cut_at_its_words() {
        String text = "One two three four five six seven.";

        assertThat(chunker(3, 0).chunk(text)).containsExactly("One two three", "four five six", "seven.");
    }

    @Test
    void the_next_chunk_begins_with_the_last_pieces_of_the_one_before_that_fit_the_overlap() {
        String text = "A b. C d. E f. G h.";

        assertThat(chunker(4, 2).chunk(text)).containsExactly("A b. C d.", "C d. E f.", "E f. G h.");
    }

    @Test
    void the_overlap_takes_no_piece_longer_than_it() {
        String text = "A b c. D. E f.";

        assertThat(chunker(4, 2).chunk(text)).containsExactly("A b c. D.", "D. E f.");
    }

    @Test
    void only_a_word_longer_than_a_chunk_is_cut_inside() {
        TokenCounter characters = text -> text.length();
        DefaultChunker chunker = DefaultChunker.of(characters).withMaxTokens(4).withOverlapTokens(0);

        assertThat(chunker.chunk("ab abcdefghij cd")).containsExactly("ab", "abcd", "efgh", "ij cd");
    }

    @Test
    void a_blank_text_has_no_chunks() {
        assertThat(chunker(5, 0).chunk(null)).isEmpty();
        assertThat(chunker(5, 0).chunk(" \n\n \t")).isEmpty();
    }

    @Test
    void the_estimate_counts_four_characters_a_token() {
        assertThat(DefaultChunker.of(TokenCounter.ESTIMATE).withMaxTokens(2).withOverlapTokens(0)
                .chunk("aaaa bbb. cccc")).containsExactly("aaaa bbb.", "cccc");
    }

    @Test
    void the_overlap_must_be_less_than_the_maximum_whatever_order_they_are_set_in() {
        assertThat(DefaultChunker.of(WORDS).withMaxTokens(60).withOverlapTokens(0).chunk("a b")).containsExactly("a b");
        assertThat(DefaultChunker.of(WORDS).withOverlapTokens(0).withMaxTokens(60).chunk("a b")).containsExactly("a b");

        assertThatThrownBy(() -> chunker(4, 4).chunk("a b")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("overlapTokens (4) must be less than maxTokens (4)");
        assertThatThrownBy(() -> chunker(0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> chunker(4, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DefaultChunker.of(null)).isInstanceOf(NullPointerException.class);
    }
}
