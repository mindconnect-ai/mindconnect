package ai.mindconnect.agent.chat.ui.command;

import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionSkillCatalog;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Chat UI: what a line that begins with a slash can name in one chat — the commands the chat brings itself, the commands other
 * modules contribute and the skills the chat's agent may load — and what a typed text therefore is. A command wins a
 * name over a skill, a built-in one over a contributed one; a slash followed by anything else is an ordinary message.
 */
public final class ChatCommandCatalog {

    private final Supplier<List<ChatCommand>> builtInCommands;
    private final Supplier<List<ChatCommand>> contributedCommands;
    private final ManagementRuntime runtime;

    public ChatCommandCatalog(Supplier<List<ChatCommand>> builtInCommands,
                              Supplier<List<ChatCommand>> contributedCommands, ManagementRuntime runtime) {
        this.builtInCommands = builtInCommands;
        this.contributedCommands = contributedCommands;
        this.runtime = runtime;
    }

    public List<ChatCommandOffer> offeredFor(ManagedSessionHandle chat) {
        List<ChatCommand> commands = commands();
        Stream<ChatCommandOffer> skillOffers = usableSkills(chat).stream()
                .filter(skill -> commands.stream().noneMatch(command -> names(command, "/" + skill.name())))
                .map(skill -> new ChatCommandOffer("/" + skill.name(), skill.description(), ChatInput.Skill.GROUP));
        return Stream.concat(commands.stream()
                .map(command -> new ChatCommandOffer(command.name(), command.description(), ChatCommand.GROUP)),
                skillOffers).toList();
    }

    public ChatInput resolve(ManagedSessionHandle chat, String text) {
        String line = text.strip();
        if (!line.startsWith("/")) {
            return new ChatInput.Message(text);
        }
        String[] nameAndRest = line.split("\\s+", 2);
        String name = nameAndRest[0];
        String rest = nameAndRest.length > 1 ? nameAndRest[1] : "";
        Optional<ChatCommand> command = commands().stream().filter(known -> names(known, name)).findFirst();
        if (command.isPresent()) {
            return new ChatInput.Command(command.get(), rest);
        }
        return usableSkills(chat).stream().filter(skill -> skill.name().equalsIgnoreCase(name.substring(1))).findFirst()
                .<ChatInput>map(skill -> new ChatInput.Skill(skill.name(), line))
                .orElseGet(() -> new ChatInput.Message(text));
    }

    private List<ChatCommand> commands() {
        Map<String, ChatCommand> byName = new LinkedHashMap<>();
        Stream.concat(builtInCommands.get().stream(), contributedCommands.get().stream())
                .forEach(command -> byName.putIfAbsent(command.name().toLowerCase(Locale.ROOT), command));
        return List.copyOf(byName.values());
    }

    private static boolean names(ChatCommand command, String typed) {
        return command.name().equalsIgnoreCase(typed);
    }

    private List<SkillDefinition> usableSkills(ManagedSessionHandle chat) {
        Session session = chat.getSession();
        if (session.agent() == null) {
            return List.of();
        }
        return runtime.find(SessionSkillCatalog.class)
                .map(catalog -> catalog.usableBy(session.agent(), session).all())
                .orElse(List.of());
    }
}
