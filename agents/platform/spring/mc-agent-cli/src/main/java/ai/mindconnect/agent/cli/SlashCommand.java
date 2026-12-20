package ai.mindconnect.agent.cli;

import java.util.function.BiFunction;

import ai.mindconnect.agent.management.domain.ManagedSession;

/**
 * A command typed at the prompt that only reads or changes the session and prints a text: the way a
 * feature joins the CLI as a bean, without one more field and one more branch in {@link CliRunner}.
 */
public interface SlashCommand {

    /** What is typed, with its slash: {@code /model}. */
    String name();

    /** The line {@code /help} shows after the name. */
    String usage();

    /** @param argument what follows the name, trimmed; empty when nothing does */
    String run(ManagedSession session, String argument);

    static SlashCommand of(String name, String usage, BiFunction<ManagedSession, String, String> run) {
        return new SlashCommand() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String usage() {
                return usage;
            }

            @Override
            public String run(ManagedSession session, String argument) {
                return run.apply(session, argument);
            }
        };
    }
}
