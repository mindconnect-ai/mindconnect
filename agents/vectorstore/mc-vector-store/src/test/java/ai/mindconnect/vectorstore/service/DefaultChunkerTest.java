package ai.mindconnect.vectorstore.service;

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
    void an_overlap_not_set_is_half_the_maximum() {
        DefaultChunker chunker = DefaultChunker.of(WORDS).withMaxTokens(200);

        assertThat(chunker.overlapTokens()).isEqualTo(100);
        assertThat(chunker.chunk("a b")).containsExactly("a b");
        assertThat(DefaultChunker.of(WORDS).withMaxTokens(1).overlapTokens()).isZero();
        assertThat(DefaultChunker.of(WORDS).withOverlapTokens(10).withMaxTokens(200).overlapTokens()).isEqualTo(10);
    }

    @Test
    void the_overlap_must_be_less_than_the_maximum_whatever_order_they_are_set_in() {
        assertThat(DefaultChunker.of(WORDS).withMaxTokens(60).withOverlapTokens(0).chunk("a b")).containsExactly("a b");
        assertThat(DefaultChunker.of(WORDS).withOverlapTokens(0).withMaxTokens(60).chunk("a b")).containsExactly("a b");
        assertThat(DefaultChunker.of(WORDS).withOverlapTokens(100).withMaxTokens(200).chunk("a b"))
                .as("an overlap set before a maximum it is less than").containsExactly("a b");

        DefaultChunker overlapFirst = DefaultChunker.of(WORDS).withOverlapTokens(100).withMaxTokens(60);
        DefaultChunker maximumFirst = DefaultChunker.of(WORDS).withMaxTokens(60).withOverlapTokens(100);
        for (DefaultChunker refused : java.util.List.of(overlapFirst, maximumFirst, chunker(4, 4))) {
            assertThatThrownBy(() -> refused.chunk("a b")).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("must be less than maxTokens");
            assertThatThrownBy(refused::version).isInstanceOf(IllegalStateException.class);
        }
        assertThat(DefaultChunker.of(WORDS).withOverlapTokens(100).withMaxTokens(60).withMaxTokens(200).version())
                .as("valid once the maximum is raised").endsWith(":200:100");
        assertThatThrownBy(() -> chunker(0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> chunker(4, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DefaultChunker.of(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void a_sentence_too_long_for_a_chunk_is_cut_at_its_lines_before_its_words() {
        String text = "one two\nthree four five\nsix";

        assertThat(chunker(3, 0).chunk(text)).containsExactly("one two", "three four five", "six");
    }

    @Test
    void cjk_sentences_end_at_their_full_stops_without_a_blank() {
        TokenCounter characters = String::length;
        DefaultChunker chunker = DefaultChunker.of(characters).withMaxTokens(8).withOverlapTokens(0);

        assertThat(chunker.chunk("今天天气很好。我们去公园吧！你来吗？好．")).containsExactly("今天天气很好。", "我们去公园吧！", "你来吗？好．");
    }

    @Test
    void a_cut_never_parts_the_two_chars_of_an_emoji() {
        TokenCounter chars = String::length;
        DefaultChunker chunker = DefaultChunker.of(chars).withMaxTokens(4).withOverlapTokens(0);
        String emoji = "\uD83D\uDE00";

        java.util.List<String> chunks = chunker.chunk("abc" + emoji + "def" + emoji);

        assertThat(String.join("", chunks)).isEqualTo("abc" + emoji + "def" + emoji);
        assertThat(chunks).allSatisfy(chunk -> {
            assertThat(Character.isHighSurrogate(chunk.charAt(chunk.length() - 1))).as(chunk).isFalse();
            assertThat(Character.isLowSurrogate(chunk.charAt(0))).as(chunk).isFalse();
        });
    }

    @Test
    @org.junit.jupiter.api.Timeout(10)
    void a_megabyte_without_a_blank_is_cut_counting_windows_not_the_rest_each_time() {
        java.util.concurrent.atomic.AtomicLong counted = new java.util.concurrent.atomic.AtomicLong();
        TokenCounter counting = text -> {
            counted.addAndGet(text.length());
            return TokenCounter.ESTIMATE.count(text);
        };
        String text = "x".repeat(1 << 20);

        java.util.List<String> chunks = DefaultChunker.of(counting).withMaxTokens(800).withOverlapTokens(0).chunk(text);

        assertThat(String.join("", chunks)).isEqualTo(text);
        assertThat(chunks).allSatisfy(chunk -> assertThat(TokenCounter.ESTIMATE.count(chunk)).isLessThanOrEqualTo(800));
        assertThat(counted.get()).as("characters counted, a few times the text").isLessThan(20L << 20);
    }

    @Test
    void the_estimate_fills_a_chunk_of_short_words_counting_them_joined() {
        String text = ("a b c d e f g h i j ".repeat(100)).strip();      // 1999 characters: 500 tokens joined

        java.util.List<String> chunks = DefaultChunker.of(TokenCounter.ESTIMATE).withMaxTokens(100).withOverlapTokens(0)
                .chunk(text);

        assertThat(chunks).allSatisfy(chunk -> assertThat(TokenCounter.ESTIMATE.count(chunk)).isLessThanOrEqualTo(100));
        assertThat(chunks).as("about 500 / 100, not one word a token").hasSizeLessThanOrEqualTo(6);
        assertThat(String.join(" ", chunks)).isEqualTo(text);
    }

    @Test
    void the_overlap_of_short_words_is_counted_joined_too() {
        java.util.List<String> words = new java.util.ArrayList<>();
        for (char first = 'a'; first <= 'h'; first++) {
            for (char second = 'a'; second <= 'z'; second++) {
                words.add("" + first + second);
            }
        }
        String text = String.join(" ", words);      // two letters and a blank: three quarters of a token each

        java.util.List<String> chunks = DefaultChunker.of(TokenCounter.ESTIMATE).withMaxTokens(40).withOverlapTokens(20)
                .chunk(text);

        String first = chunks.get(0);
        String second = chunks.get(1);
        int shared = 0;
        for (int length = 1; length <= second.length(); length++) {
            if (first.endsWith(second.substring(0, length))) {
                shared = length;
            }
        }
        String overlap = second.substring(0, shared);
        assertThat(TokenCounter.ESTIMATE.count(overlap)).isLessThanOrEqualTo(20);
        assertThat(overlap.split(" ")).as("more words than one a token").hasSizeGreaterThan(20);
        assertThat(chunks).allSatisfy(chunk -> assertThat(TokenCounter.ESTIMATE.count(chunk)).isLessThanOrEqualTo(40));
    }

    @Test
    void a_long_list_without_blank_lines_keeps_its_line_breaks() {
        String text = "- one two\n- three four\n- five six\n- seven eight";

        assertThat(chunker(6, 0).chunk(text)).containsExactly("- one two\n- three four", "- five six\n- seven eight");
    }

    @Test
    void sentences_split_at_a_line_break_are_joined_by_one() {
        String text = "One two.\nThree four. Five six.";

        assertThat(chunker(5, 0).chunk(text)).containsExactly("One two.\nThree four.", "Five six.");
    }

    @Test
    void the_version_names_the_counter_the_maximum_and_the_overlap() {
        DefaultChunker estimate = DefaultChunker.of(TokenCounter.ESTIMATE);

        assertThat(estimate.version()).isEqualTo("DefaultChunker:" + TokenCounter.class.getName() + ":800:400");
        assertThat(estimate.withMaxTokens(200).version()).isNotEqualTo(estimate.version());
        assertThat(estimate.withOverlapTokens(0).version()).isNotEqualTo(estimate.version());
        assertThat(DefaultChunker.of(WORDS).version()).isNotEqualTo(estimate.version());
    }
}
