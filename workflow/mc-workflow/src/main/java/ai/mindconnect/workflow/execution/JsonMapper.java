package ai.mindconnect.workflow.execution;

import java.util.List;

/**
 * Minimal JSON contract the engine uses at runtime; the implementation comes
 * from a serialization module, so the engine depends on no JSON library.
 */
public interface JsonMapper {

    String stringify(Object object);

    <T> T parse(String json, Class<T> type);

    <T> List<T> parseList(String json, Class<T> itemType);
}
