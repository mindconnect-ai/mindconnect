package ai.mindconnect.agent.runtime.capabilities.skill;

import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.capabilities.port.out.SkillResolver;
import ai.mindconnect.agent.runtime.api.domain.Session;

/**
 * Where a session's skills come from: a list in code, the files of the
 * project it works in, a user's own files, a store. Contributed; the
 * {@link SkillPlugin} binds every one to the session once per turn and hands
 * the loop the skills as a {@link SkillResolver} — the same port a bare loop
 * reads its skills from.
 */
@FunctionalInterface
public interface SessionSkillResolver {

    SkillResolver forSession(Session session);

    /**
     * Several as one, the contribution installed first winning a name. Takes a
     * supplier because resolvers are contributed and the list is not complete
     * until every plugin is installed.
     */
    static SessionSkillResolver firstOf(Supplier<List<SessionSkillResolver>> sessionSkillResolver) {
        return session -> SkillResolver.firstOf(sessionSkillResolver.get().stream()
                .map(each -> each.forSession(session))
                .toList());
    }

    /** Skills that are the same in every session. */
    static SessionSkillResolver of(SkillResolver skillResolver) {
        return session -> skillResolver;
    }
}
