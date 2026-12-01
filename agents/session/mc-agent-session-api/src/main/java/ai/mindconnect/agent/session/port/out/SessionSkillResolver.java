package ai.mindconnect.agent.session.port.out;

import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.session.domain.Session;

/**
 * Where a session's skills come from: a list in code, the files of the
 * project it works in, a user's own files, a store. Contributed; the
 * {@code SkillPlugin} binds every one to the session once per turn and hands
 * the loop the skills as a {@link SkillResolver} — the same port a bare loop
 * reads its skills from.
 */
@FunctionalInterface
public interface SessionSkillResolver {

    SkillResolver forSession(Session session);

    /** Several as one, the one named first winning a name. */
    static SessionSkillResolver combined(SessionSkillResolver... resolvers) {
        return combined(List.of(resolvers));
    }

    /** As {@link #combined(SessionSkillResolver...)}, for resolvers gathered at run time. */
    static SessionSkillResolver combined(List<SessionSkillResolver> resolvers) {
        List<SessionSkillResolver> fixed = List.copyOf(resolvers);
        return combinedEachTime(() -> fixed);
    }

    /**
     * Several as one, the first contribution in order ({@code Ordered}, else as installed) winning a name; the list is read anew
     * each time it is asked, because resolvers are contributed and the list is not complete until
     * every plugin is installed.
     */
    static SessionSkillResolver combinedEachTime(Supplier<List<SessionSkillResolver>> resolvers) {
        return session -> SkillResolver.combined(resolvers.get().stream()
                .map(each -> each.forSession(session))
                .toList());
    }

    /** Skills that are the same in every session. */
    static SessionSkillResolver of(SkillResolver skillResolver) {
        return session -> skillResolver;
    }
}
