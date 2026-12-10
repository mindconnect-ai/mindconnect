package ai.mindconnect.webscraper;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StringWildcardMatcherTest {

    @Test
    void a_star_matches_any_run_of_characters() {
        assertThat(StringWildcardMatcher.isMatch("hello", "he*o")).isTrue();
        assertThat(StringWildcardMatcher.isMatch("hello", "*lo")).isTrue();
        assertThat(StringWildcardMatcher.isMatch("hello", "he*")).isTrue();
        assertThat(StringWildcardMatcher.isMatch("hello", "h*l*o")).isTrue();
        assertThat(StringWildcardMatcher.isMatch("hello", "*")).isTrue();
    }

    @Test
    void text_the_pattern_does_not_cover_does_not_match() {
        assertThat(StringWildcardMatcher.isMatch("hello", "he*la")).isFalse();
        assertThat(StringWildcardMatcher.isMatch("hello", "*x")).isFalse();
    }
}
