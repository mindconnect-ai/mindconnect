package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.jline.reader.Candidate;
import org.jline.reader.impl.DefaultParser;
import org.junit.jupiter.api.Test;

class SlashCommandCompleterTest {

    private final SlashCommandCompleter completer = new SlashCommandCompleter(List.of("/model", "/mcp"));

    private List<String> offeredAt(String line) {
        List<Candidate> candidates = new ArrayList<>();
        completer.complete(null, new DefaultParser().parse(line, line.length()), candidates);
        return candidates.stream().map(Candidate::value).toList();
    }

    @Test
    void the_first_word_of_a_line_that_begins_with_a_slash_is_offered_the_commands() {
        assertThat(offeredAt("/m")).containsExactly("/model", "/mcp");
        assertThat(offeredAt("/")).containsExactly("/model", "/mcp");
    }

    @Test
    void a_message_and_a_commands_argument_are_offered_nothing() {
        assertThat(offeredAt("mo")).isEmpty();
        assertThat(offeredAt("")).isEmpty();
        assertThat(offeredAt("/cd /m")).isEmpty();
        assertThat(offeredAt("look at /m")).isEmpty();
    }
}
