package ai.mindconnect.agent.chat.ui.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionSkillCatalog;
import ai.mindconnect.ui.endpoint.UiResponse;

/** Chat UI tests: what the composer offers after a slash in one chat, and what a typed text is taken for. */
class ChatCommandCatalogTest {

    private static final AgentDefinition CODER = AgentDefinition.of("coder", "any").withInstructions("You code.");
    private static final Session SESSION = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), CODER,
            Map.of(), Instant.EPOCH);

    private final ChatCommand compress = command("/compress", "Summarise");
    private final ChatCommand contributedReport = command("/report", "Write the report");
    private final ChatCommand contributedCompress = command("/compress", "Another compress");
    private final ManagementRuntime runtime = mock(ManagementRuntime.class);
    private final ManagedSessionHandle chat = mock(ManagedSessionHandle.class);
    private final ChatCommandCatalog catalog = new ChatCommandCatalog(() -> List.of(compress),
            () -> List.of(contributedReport, contributedCompress), runtime);

    ChatCommandCatalogTest() {
        when(chat.getSession()).thenReturn(SESSION);
        usableSkills(SkillDefinition.of("java-test", "How tests are written.", "Write a main."),
                SkillDefinition.of("Compress", "A skill named as a command.", "Never reached."));
    }

    @Test
    void commands_are_offered_before_skills_each_name_once_and_a_command_hides_the_skill_of_its_name() {
        assertThat(catalog.offeredFor(chat)).containsExactly(
                new ChatCommandOffer("/compress", "Summarise", "Commands"),
                new ChatCommandOffer("/report", "Write the report", "Commands"),
                new ChatCommandOffer("/java-test", "How tests are written.", "Skills"));
    }

    @Test
    void a_chat_without_a_skill_plugin_or_without_an_agent_is_offered_the_commands_alone() {
        when(runtime.find(SessionSkillCatalog.class)).thenReturn(Optional.empty());
        assertThat(catalog.offeredFor(chat)).extracting(ChatCommandOffer::group).containsOnly("Commands");

        usableSkills(SkillDefinition.of("java-test", "How tests are written.", "Write a main."));
        when(chat.getSession()).thenReturn(new Session(SessionId.of("s2"), UserId.of("ada"), Optional.empty(), null,
                Map.of(), Instant.EPOCH));
        assertThat(catalog.offeredFor(chat)).extracting(ChatCommandOffer::group).containsOnly("Commands");
        assertThat(catalog.resolve(chat, "/java-test now")).isEqualTo(new ChatInput.Message("/java-test now"));
    }

    @Test
    void a_command_is_resolved_with_what_follows_its_name_as_the_argument() {
        assertThat(catalog.resolve(chat, "/compress")).isEqualTo(new ChatInput.Command(compress, ""));
        assertThat(catalog.resolve(chat, "  /report   the third   quarter \n"))
                .isEqualTo(new ChatInput.Command(contributedReport, "the third   quarter"));
        assertThat(catalog.resolve(chat, "/report\nline two"))
                .isEqualTo(new ChatInput.Command(contributedReport, "line two"));
    }

    @Test
    void the_chats_own_command_wins_a_name_over_a_contributed_one_and_over_a_skill_whatever_the_case() {
        assertThat(catalog.resolve(chat, "/compress")).isEqualTo(new ChatInput.Command(compress, ""));
        assertThat(catalog.resolve(chat, "/Compress now")).isEqualTo(new ChatInput.Command(compress, "now"));
    }

    @Test
    void a_skill_is_resolved_whatever_the_case_under_its_own_name_with_the_line_as_typed() {
        assertThat(catalog.resolve(chat, "/Java-Test write one for Foo"))
                .isEqualTo(new ChatInput.Skill("java-test", "/Java-Test write one for Foo"));
        assertThat(catalog.resolve(chat, "/java-test")).isEqualTo(new ChatInput.Skill("java-test", "/java-test"));
    }

    @Test
    void a_skill_message_keeps_the_typed_line_on_top_and_names_the_skill_to_load_under_it() {
        assertThat(new ChatInput.Skill("java-test", "/Java-Test write one for Foo").message())
                .isEqualTo("/Java-Test write one for Foo\n\nLoad the skill \"java-test\" with the `skill` tool before "
                        + "anything else, then follow it for this message.");
    }

    @Test
    void anything_else_is_an_ordinary_message_left_as_it_was_typed() {
        for (String text : List.of("hello", "/etc/hosts is broken", "/compressed", "/java-tester x", "/", "/ compress",
                "a /compress in the middle", " not /report")) {
            assertThat(catalog.resolve(chat, text)).isEqualTo(new ChatInput.Message(text));
        }
    }

    private void usableSkills(SkillDefinition... skills) {
        SessionSkillCatalog skillCatalog = (agent, session) -> agent == CODER && session == SESSION
                ? SkillResolver.of(skills) : SkillResolver.of();
        when(runtime.find(SessionSkillCatalog.class)).thenReturn(Optional.of(skillCatalog));
    }

    private static ChatCommand command(String name, String description) {
        return new ChatCommand() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return description;
            }

            @Override
            public UiResponse run(ChatCommandRequest request) {
                return UiResponse.done();
            }
        };
    }
}
