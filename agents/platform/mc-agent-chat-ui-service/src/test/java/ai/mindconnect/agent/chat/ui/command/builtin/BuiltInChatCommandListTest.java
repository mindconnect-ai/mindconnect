package ai.mindconnect.agent.chat.ui.command.builtin;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.chat.ui.command.ChatCommand;

/** Chat UI tests: the chat's own commands are there, in the order they are offered, once they are assembled. */
class BuiltInChatCommandListTest {

    @Test
    void the_list_is_empty_until_it_is_assembled_and_then_holds_the_five_commands_in_their_order() {
        BuiltInChatCommandList commands = new BuiltInChatCommandList();
        assertThat(commands.get()).isEmpty();

        commands.assemble(null, null, null, null);

        assertThat(commands.get()).extracting(ChatCommand::name)
                .containsExactly("/new", "/fork-as-child", "/compress", "/cd", "/model");
    }
}
