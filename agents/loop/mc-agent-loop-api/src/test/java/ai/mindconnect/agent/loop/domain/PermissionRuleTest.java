package ai.mindconnect.agent.loop.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PermissionRuleTest {

    @Test
    void a_rule_without_a_star_covers_only_the_tool_of_its_name() {
        PermissionRule rule = PermissionRule.allow("bash");

        assertThat(rule.covers("bash")).isTrue();
        assertThat(rule.covers("bash_output")).isFalse();
        assertThat(rule.covers("my_bash")).isFalse();
    }

    @Test
    void the_star_alone_covers_every_tool() {
        assertThat(PermissionRule.deny("*").covers("bash")).isTrue();
        assertThat(PermissionRule.deny("*").covers("fs_read_text_file")).isTrue();
    }

    @Test
    void a_star_in_a_name_stands_for_any_run_of_characters() {
        PermissionRule server = PermissionRule.allow("fs_*");

        assertThat(server.covers("fs_read_text_file")).isTrue();
        assertThat(server.covers("fs_")).isTrue();
        assertThat(server.covers("gh_list_issues")).isFalse();
        assertThat(server.covers("my_fs_read")).isFalse();

        PermissionRule middle = PermissionRule.ask("fs_*_file");
        assertThat(middle.covers("fs_write_file")).isTrue();
        assertThat(middle.covers("fs_read_text_file")).isTrue();
        assertThat(middle.covers("fs_list_directory")).isFalse();
        assertThat(middle.covers("fs_write_file_now")).isFalse();

        assertThat(PermissionRule.deny("*_write*").covers("file_write")).isTrue();
        assertThat(PermissionRule.deny("*_write*").covers("bash")).isFalse();
    }
}
