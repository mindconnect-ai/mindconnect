package ai.mindconnect.agent.plugin.jtokkit;

import static org.assertj.core.api.Assertions.assertThat;


import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.agent.session.plugin.SessionPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** A tokenizer counts what a model counts, and replaces the estimate the plugins bring. */
class TokenizerPluginTest {

    @Test
    void installed_after_the_capabilities_it_is_the_counter_that_answers() {
        PluginRegistry registry = new DefaultPluginRegistry()
                .install(new SessionPlugin());
        int estimated = registry.get(TokenCounter.class).count("hello world");

        registry.install(new JtokkitTokenizerPlugin());
        TokenCounter counter = registry.get(TokenCounter.class);

        assertThat(counter.count("hello world")).as("two words, two tokens").isEqualTo(2);
        assertThat(counter.count("")).isZero();
        assertThat(counter.count((String) null)).isZero();
        assertThat(counter.count("Donaudampfschifffahrtsgesellschaftskapitän"))
                .as("a long word is several tokens, not one").isGreaterThan(5);
        assertThat(estimated).as("the estimate it replaces goes by length").isNotEqualTo(2);
        assertThat(counter.name()).as("named by its encoding, what a chunk's version says")
                .isEqualTo("jtokkit:o200k_base");
        assertThat(TokenCounter.ESTIMATE.name()).isEqualTo(TokenCounter.class.getName());
    }
}
