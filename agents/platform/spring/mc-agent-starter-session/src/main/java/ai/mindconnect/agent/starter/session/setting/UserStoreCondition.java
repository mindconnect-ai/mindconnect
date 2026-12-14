package ai.mindconnect.agent.starter.session.setting;

import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.ClassUtils;

import ai.mindconnect.plugin.setting.Persistence;

/**
 * Whether the users are kept by the persistence starter of the installation's kind:
 * {@code mc-agent-starter-file} under {@code file}, {@code mc-agent-starter-postgres} under {@code postgres}.
 * Under {@code memory}, or without that starter, the runtime still has users, but nobody signs in to them:
 * the security configuration stays away and the namespaces know no user behind a request.
 * Named, not referenced: neither starter is a dependency of this one.
 */
public class UserStoreCondition extends SpringBootCondition {

    private static final String FILE_STARTER = "ai.mindconnect.agent.starter.file.FilePersistenceAutoConfiguration";
    private static final String POSTGRES_STARTER = "ai.mindconnect.agent.starter.postgres.PostgresPersistenceConfig";

    /** Whether the installation of this environment keeps its users in the stores of its persistence starter. */
    public static boolean present(Environment environment, ClassLoader classLoader) {
        return switch (PropertySetting.persistence(environment)) {
            case FILE -> ClassUtils.isPresent(FILE_STARTER, classLoader);
            case POSTGRES -> ClassUtils.isPresent(POSTGRES_STARTER, classLoader);
            case MEMORY -> false;
        };
    }

    @Override
    public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Persistence persistence = PropertySetting.persistence(context.getEnvironment());
        return new ConditionOutcome(present(context.getEnvironment(), context.getClassLoader()),
                "users of persistence " + persistence + " kept by its starter");
    }
}
