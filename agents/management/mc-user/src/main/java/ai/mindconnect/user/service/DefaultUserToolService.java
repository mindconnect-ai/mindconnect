package ai.mindconnect.user.service;

import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.user.port.in.UserToolService;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolChange;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.out.UserToolRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Keeps each user's own tools over a repository, under the rules of {@link UserToolService}. */
public class DefaultUserToolService implements UserToolService {

    private final UserToolRepository userToolRepository;
    private final Clock clock;
    private final Map<UserId, Object> locks = new ConcurrentHashMap<>();

    public DefaultUserToolService(UserToolRepository userToolRepository) {
        this(userToolRepository, Clock.systemUTC());
    }

    public DefaultUserToolService(UserToolRepository userToolRepository, Clock clock) {
        this.userToolRepository = Objects.requireNonNull(userToolRepository, "userToolRepository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public List<UserTool> getUserTools(UserId userId) {
        Objects.requireNonNull(userId, "userId");
        return userToolRepository.findByUser(userId).stream()
                .sorted(Comparator.comparing(UserTool::effectiveName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Override
    public List<UserTool> getUserTools(UserId userId, AgentId agentId) {
        return getUserTools(userId).stream().filter(tool -> tool.appliesTo(agentId)).toList();
    }

    @Override
    public Optional<UserTool> findUserTool(UserId userId, UserToolId id) {
        return userToolRepository.findById(id).filter(tool -> tool.userId().equals(userId));
    }

    @Override
    public UserTool create(UserId userId, NewUserTool tool) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(tool, "tool");
        synchronized (lockFor(userId)) {
            String alias = stripped(tool.alias().orElse(null));
            requireNameFree(userId, tool.agentId().orElse(null), alias == null ? tool.toolName() : alias, null);
            Instant now = clock.instant();
            UserTool created = new UserTool(UserToolId.random(), userId, tool.agentId().orElse(null), tool.toolName(),
                    alias, tool.description().orElse(null), tool.params(), true,
                    tighten(tool.needsApproval().orElse(null)),
                    tool.members(), now, now);
            userToolRepository.save(created);
            return created;
        }
    }

    @Override
    public UserTool update(UserId userId, UserToolId id, UserToolChange change) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(change, "change");
        synchronized (lockFor(userId)) {
            return findUserTool(userId, id).map(stored -> {
                String alias = stripped(change.alias().orElse(null));
                requireNameFree(userId, stored.agentId(), alias == null ? stored.toolName() : alias, id);
                UserTool updated = stored.with(new UserToolChange(Optional.ofNullable(alias), change.description(),
                        change.params(), change.enabled(),
                        Optional.ofNullable(tighten(change.needsApproval().orElse(null)))), clock.instant());
                userToolRepository.save(updated);
                return updated;
            }).orElseThrow(() -> missing(id));
        }
    }

    @Override
    public UserTool updateMembers(UserId userId, UserToolId id, Map<String, UserTool.Member> members) {
        Objects.requireNonNull(userId, "userId");
        synchronized (lockFor(userId)) {
            return findUserTool(userId, id).map(stored -> {
                UserTool updated = stored.withMembers(members, clock.instant());
                userToolRepository.save(updated);
                return updated;
            }).orElseThrow(() -> missing(id));
        }
    }

    @Override
    public void delete(UserId userId, UserToolId id) {
        synchronized (lockFor(userId)) {
            if (findUserTool(userId, id).isEmpty()) {
                throw missing(id);
            }
            userToolRepository.deleteById(id);
        }
    }

    private static NotFoundException missing(UserToolId id) {
        return NotFoundException.of("User tool", id.value());
    }

    @Override
    public UserTool setEnabled(UserId userId, UserToolId id, boolean enabled) {
        synchronized (lockFor(userId)) {
            return findUserTool(userId, id).map(stored -> {
                UserTool updated = stored.with(UserToolChange.of(stored).withEnabled(enabled), clock.instant());
                userToolRepository.save(updated);
                return updated;
            }).orElseThrow(() -> missing(id));
        }
    }

    /**
     * Refuses a name a second binding would answer to. Two tools of one name
     * reach the model as one, and which of them runs is then an accident of
     * ordering.
     */
    private void requireNameFree(UserId userId, AgentId agentId, String name, UserToolId except) {
        boolean taken = userToolRepository.findByUser(userId).stream()
                .filter(other -> except == null || !other.id().equals(except))
                .filter(other -> sameScope(other.agentId(), agentId))
                .anyMatch(other -> other.effectiveName().equals(name));
        if (taken) {
            throw new IllegalArgumentException(
                    "You already have a tool called \"" + name + "\". Give this one another name.");
        }
    }

    /** Two bindings collide when they can be offered in the same chat. */
    private static boolean sameScope(AgentId one, AgentId other) {
        return one == null || other == null || one.equals(other);
    }

    /** Null for a missing or blank alias, else the alias without surrounding blanks. */
    private static String stripped(String alias) {
        return alias == null || alias.isBlank() ? null : alias.strip();
    }

    /** True stays true; false and null both mean "say nothing" — see the class note. */
    private static Boolean tighten(Boolean needsApproval) {
        return Boolean.TRUE.equals(needsApproval) ? Boolean.TRUE : null;
    }

    private Object lockFor(UserId id) {
        return locks.computeIfAbsent(id, k -> new Object());
    }
}
