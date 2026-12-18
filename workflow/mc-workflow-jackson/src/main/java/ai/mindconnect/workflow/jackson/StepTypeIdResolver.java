package ai.mindconnect.workflow.jackson;

import ai.mindconnect.workflow.domain.StepData;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.DatabindContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.jsontype.impl.TypeIdResolverBase;

import java.util.Optional;

/**
 * A step's {@code "type"}: its type id from the {@link StepTypeRegistry}, or the class name of a
 * step type that is not registered. Reads both, and the class names steps were stored under
 * before they had ids.
 */
public final class StepTypeIdResolver extends TypeIdResolverBase {

    private final StepTypeRegistry registry = StepTypeRegistry.current();

    @Override
    public String idFromValue(Object value) {
        return idFromValueAndType(value, value.getClass());
    }

    @Override
    public String idFromValueAndType(Object value, Class<?> suggestedType) {
        if (value instanceof StepData step) {
            return registry.idOf(step).orElse(step.getClass().getName());
        }
        return suggestedType.getName();
    }

    @Override
    public JavaType typeFromId(DatabindContext context, String id) {
        Optional<Class<? extends StepData>> type = registry.find(id).or(() -> registry.findStoredClass(id));
        if (type.isPresent()) {
            return context.constructType(type.get());
        }
        if (!id.contains(".")) {
            return null;
        }
        try {
            return context.resolveSubType(context.constructType(StepData.class), id);
        } catch (Exception notAStepClass) {
            return null;
        }
    }

    @Override
    public String getDescForKnownTypeIds() {
        return registry.ids().toString();
    }

    @Override
    public JsonTypeInfo.Id getMechanism() {
        return JsonTypeInfo.Id.CUSTOM;
    }
}
