package ai.mindconnect.agent.session.port.out;

import java.util.List;

import ai.mindconnect.agent.session.domain.Session;

/**
 * Where guards come from: a list in code, a configuration in the working
 * directory, a tenant's settings in a store. Contributed; the guards of all
 * resolvers apply, in the resolvers' order ({@code Ordered}, else as installed). Asked per
 * session, because which guards hold depends on whose session it is — a
 * guard a resolver returns for a session is active in it.
 */
public interface GuardResolver {

    default List<InputGuard> inputGuards(Session session) {
        return List.of();
    }

    default List<OutputGuard> outputGuards(Session session) {
        return List.of();
    }

    /** Guards that are the same in every session, as a program hands them over in code. */
    static GuardResolver of(List<InputGuard> inputGuards, List<OutputGuard> outputGuards) {
        List<InputGuard> input = List.copyOf(inputGuards);
        List<OutputGuard> output = List.copyOf(outputGuards);
        return new GuardResolver() {
            @Override
            public List<InputGuard> inputGuards(Session session) {
                return input;
            }

            @Override
            public List<OutputGuard> outputGuards(Session session) {
                return output;
            }
        };
    }
}
