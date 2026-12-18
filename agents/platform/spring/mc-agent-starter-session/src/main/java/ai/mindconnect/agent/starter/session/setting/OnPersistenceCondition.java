package ai.mindconnect.agent.starter.session.setting;

import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

import ai.mindconnect.plugin.setting.Persistence;

/** Whether the persistence {@link ConditionalOnPersistence} names is the installation's. */
class OnPersistenceCondition extends SpringBootCondition {

    @Override
    public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Persistence wanted = (Persistence) metadata.getAnnotationAttributes(ConditionalOnPersistence.class.getName())
                .get("value");
        Persistence set = PropertySetting.persistence(context.getEnvironment());
        return new ConditionOutcome(set == wanted, "persistence is " + set + ", wanted " + wanted);
    }
}
