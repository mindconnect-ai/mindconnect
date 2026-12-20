package ai.mindconnect.agent.starter.session.setting;

import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

import ai.mindconnect.plugin.setting.Persistence;

/** The condition behind {@link ConditionalOnUserStore}. */
class OnUserStoreCondition extends SpringBootCondition {

    @Override
    public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Persistence persistence = PropertySetting.persistence(context.getEnvironment());
        return new ConditionOutcome(PropertySetting.hasUserStore(context.getEnvironment(), context.getClassLoader()),
                "users of persistence " + persistence + " kept by its starter");
    }
}
