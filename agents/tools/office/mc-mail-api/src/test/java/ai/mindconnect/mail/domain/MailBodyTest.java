package ai.mindconnect.mail.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MailBodyTest {

    @Test
    void html_becomes_the_words_it_was_wrapping() {
        String html = "<html><head><style>p{color:red}</style></head>"
                + "<body><p>Hello <b>Alice</b>,</p><p>the invoice is attached.</p></body></html>";

        assertThat(MailBody.stripHtml(html)).isEqualTo("Hello Alice ,\n\nthe invoice is attached.");
    }

    @Test
    void a_script_block_is_dropped_with_its_content() {
        assertThat(MailBody.stripHtml("<div>Hi<script>alert('x')</script></div>")).isEqualTo("Hi");
    }

    @Test
    void line_breaks_survive_and_blank_runs_collapse() {
        assertThat(MailBody.stripHtml("a<br><br><br><br>b")).isEqualTo("a\n\nb");
    }

    @Test
    void the_common_entities_come_back_as_characters() {
        assertThat(MailBody.stripHtml("a &amp; b &lt;c&gt; &quot;d&quot;")).isEqualTo("a & b <c> \"d\"");
    }

    @Test
    void nothing_in_makes_nothing_out() {
        assertThat(MailBody.stripHtml(null)).isEmpty();
        assertThat(MailBody.stripHtml("   ")).isEmpty();
    }
}
