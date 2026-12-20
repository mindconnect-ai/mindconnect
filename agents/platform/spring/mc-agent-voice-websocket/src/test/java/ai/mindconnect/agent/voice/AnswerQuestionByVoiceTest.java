package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.voice.AnswerQuestionByVoice.Decision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The fixed-word rule that decides an approval by voice, and how the setting is read. */
class AnswerQuestionByVoiceTest {

    private final AnswerQuestionByVoice setting = AnswerQuestionByVoice.of().withEnabled(true);

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Ja                                   | YES",
            "Ja, mach das.                        | YES",
            "Ja, ok.                              | YES",
            "OK!                                  | YES",
            "okay, gerne                          | YES",
            "Mach das bitte                       | YES",
            "Yes, sure.                           | YES",
            "Nein                                 | NO",
            "Nein, lass das.                      | NO",
            "Stopp!                               | NO",
            "nein ja doch                         | NO",
            "No                                   | NO",
            "Ja nicht                             | UNCLEAR",
            "Mach das nicht                       | UNCLEAR",
            "Untertitel der Amara.org-Community   | UNCLEAR",
            "Vielen Dank fürs Zuschauen           | UNCLEAR",
            "Jaguar                               | UNCLEAR",
            "Ja ich denke schon dass das so ok ist | UNCLEAR",
            "Vielleicht                           | UNCLEAR",
            "''                                   | UNCLEAR",
    })
    void decides_by_fixed_words(String said, Decision decision) {
        assertThat(setting.decide(said)).isEqualTo(decision);
    }

    @Test
    void is_off_unless_the_agent_says_enabled_and_fills_in_what_it_leaves_out() {
        assertThat(AnswerQuestionByVoice.ofAgent(Map.of()).enabled()).isFalse();
        assertThat(AnswerQuestionByVoice.ofAgent(Map.of("voice", Map.of())).enabled()).isFalse();

        AnswerQuestionByVoice read = AnswerQuestionByVoice.ofAgent(Map.of("voice",
                Map.of(AnswerQuestionByVoice.KEY, Map.of("enabled", true))));

        assertThat(read.enabled()).isTrue();
        assertThat(read.approvalQuestion()).isEqualTo("Darf ich {tool} ausführen? Ja oder nein?");
        assertThat(read.yesWords()).contains("ja", "yes");
        assertThat(read.noWords()).contains("nein", "no");
        assertThat(read.notUnderstood()).isEqualTo("Das habe ich nicht verstanden. Ja oder nein?");
    }

    @Test
    void takes_the_agents_own_words_and_sentences_and_stores_them_as_it_reads_them() {
        AnswerQuestionByVoice own = AnswerQuestionByVoice.read(Map.of("enabled", true,
                "approvalQuestion", "May I run {tool}?", "yesWords", List.of("go"), "noWords", List.of("halt"),
                "notUnderstood", "Pardon?"));

        assertThat(own.decide("Go ahead")).isEqualTo(Decision.YES);
        assertThat(own.decide("Ja")).as("only the agent's own words count").isEqualTo(Decision.UNCLEAR);
        assertThat(own.decide("halt")).isEqualTo(Decision.NO);
        assertThat(AnswerQuestionByVoice.read(own.toMap())).isEqualTo(own);
        assertThat(AnswerQuestionByVoice.of().withEnabled(true).toMap()).as("defaults are not stored")
                .isEqualTo(Map.of("enabled", true));
    }
}
