package ai.mindconnect.agent.api.service.access;

import java.util.List;

/**
 * A group of a namespace, as a grant names it ({@code group:<name>}).
 *
 * @param name    the group's name
 * @param members its members' e-mail addresses, sorted
 */
public record Group(String name, List<String> members) {

    public Group {
        members = List.copyOf(members);
    }
}
