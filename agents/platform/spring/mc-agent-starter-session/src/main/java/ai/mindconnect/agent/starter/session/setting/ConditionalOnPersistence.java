package ai.mindconnect.agent.starter.session.setting;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.context.annotation.Conditional;

import ai.mindconnect.plugin.setting.Persistence;

/**
 * Applies where the installation's stores are of this kind, as {@link PropertySetting#persistence}
 * reads it: {@code mindconnect.persistence.kind}, formerly {@code mindconnect.persistence}, by default
 * {@code file}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@Documented
@Conditional(OnPersistenceCondition.class)
public @interface ConditionalOnPersistence {

    Persistence value();
}
