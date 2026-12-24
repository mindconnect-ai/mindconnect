package ai.mindconnect.agent.chat.ui.command;

/** Chat UI: what a text typed into the composer is — a command to run, a skill to apply, or a message as it stands. */
public sealed interface ChatInput {

    record Command(ChatCommand command, String argument) implements ChatInput {
    }

    /**
     * A message that names a skill first. The typed line stays on top, so the conversation shows what the person
     * wrote; the line under it is what makes the agent load the skill before it answers.
     */
    record Skill(String name, String typed) implements ChatInput {

        public static final String GROUP = "Skills";

        public String message() {
            return typed + "\n\nLoad the skill \"" + name + "\" with the `skill` tool before anything else, "
                    + "then follow it for this message.";
        }
    }

    record Message(String text) implements ChatInput {
    }
}
