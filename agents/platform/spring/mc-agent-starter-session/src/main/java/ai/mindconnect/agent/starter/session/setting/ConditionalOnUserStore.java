package ai.mindconnect.agent.starter.session.setting;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.context.annotation.Conditional;

/**
 * Applies where the users are kept by the persistence starter of the installation's kind, as
 * {@link PropertySetting#hasUserStore} says: {@code mc-agent-starter-file} under {@code file},
 * {@code mc-agent-starter-postgres} under {@code postgres}. Under {@code memory}, or without that starter,
 * the runtime still has users, but nobody signs in to them.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@Documented
@Conditional(OnUserStoreCondition.class)
public @interface ConditionalOnUserStore {
}
