package ai.mindconnect.llm.management.api.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LlmProviderTest {

    @Test
    void ofFindsOursByTheirId() {
        assertThat(LlmProvider.of("ANTHROPIC")).isSameAs(StandardLlmProvider.ANTHROPIC);
    }

    @Test
    void ofKeepsAProviderThatIsNoneOfOursByItsIdAlone() {
        LlmProvider own = LlmProvider.of("MY_CLOUD");

        assertThat(own).isEqualTo(new NamedLlmProvider("MY_CLOUD"));
        assertThat(own.label()).isEqualTo("MY_CLOUD");
        assertThat(own.defaultBaseUrl()).isNull();
        assertThat(own.defaultCapabilities()).isEmpty();
        assertThat(own.baseUrlOr("https://my.cloud")).isEqualTo("https://my.cloud");
    }
}
