package ai.mindconnect.workflow.jackson;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.DeserializationConfig;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.jsontype.NamedType;
import com.fasterxml.jackson.databind.jsontype.TypeDeserializer;
import com.fasterxml.jackson.databind.jsontype.impl.AsPropertyTypeDeserializer;
import com.fasterxml.jackson.databind.jsontype.impl.StdTypeResolverBuilder;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.Collection;

/**
 * Reads a step's type from {@code "type"} or, in a workflow stored before steps had type ids,
 * from {@code "@class"}, which wins when both are there: an old file's {@code "type"} was only
 * shown, never read.
 */
public final class StepTypeResolverBuilder extends StdTypeResolverBuilder {

    /** Where steps named their class before they were stored by type id. */
    static final String STORED_CLASS_PROPERTY = "@class";

    @Override
    public TypeDeserializer buildTypeDeserializer(DeserializationConfig config, JavaType baseType,
                                                  Collection<NamedType> subtypes) {
        TypeDeserializer standard = super.buildTypeDeserializer(config, baseType, subtypes);
        return standard instanceof AsPropertyTypeDeserializer byProperty
                ? new StepTypeDeserializer(byProperty, null) : standard;
    }

    static final class StepTypeDeserializer extends AsPropertyTypeDeserializer {

        StepTypeDeserializer(AsPropertyTypeDeserializer source, BeanProperty property) {
            super(source, property);
        }

        @Override
        public TypeDeserializer forProperty(BeanProperty property) {
            return property == _property ? this : new StepTypeDeserializer(this, property);
        }

        @Override
        public Object deserializeTypedFromObject(JsonParser parser, DeserializationContext context) throws IOException {
            JsonNode tree = context.readTree(parser);
            if (!(tree instanceof ObjectNode step)) {
                return context.reportInputMismatch(_baseType, "A step is a JSON object, not: %s", tree);
            }
            JsonNode storedClass = step.remove(STORED_CLASS_PROPERTY);
            JsonNode type = step.remove(_typePropertyName);
            String id = storedClass != null && storedClass.isTextual() ? storedClass.asText()
                    : type != null && type.isTextual() ? type.asText() : null;
            if (id == null) {
                throw context.missingTypeIdException(_baseType, "a step names its type in \""
                        + _typePropertyName + "\"; known type ids = " + _idResolver.getDescForKnownTypeIds());
            }
            JsonDeserializer<Object> deserializer = _findDeserializer(context, id);
            JsonParser stepParser = step.traverse(parser.getCodec());
            stepParser.nextToken();
            return deserializer.deserialize(stepParser, context);
        }
    }
}
