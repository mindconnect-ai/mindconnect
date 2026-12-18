package ai.mindconnect.workflow.dsl.puml.spi;

import ai.mindconnect.workflow.domain.StepData;

import java.util.*;

/**
 * Registry of {@link DslStepBuilder} instances, the built-in ones plus those
 * discovered via {@link ServiceLoader}; type names match case-insensitively.
 */
public class DslStepBuilderRegistry {

    private final Map<String, DslStepBuilder> builders = new LinkedHashMap<>();

    public DslStepBuilderRegistry() {
        register(new AssignDslStepBuilder());
        loadOptionalBuilder("ai.mindconnect.workflow.dsl.puml.spi.CodeDslStepBuilder");

        // Under "httpcall" too: HttpCallData's type is "httpcall", so serialized
        // files round-trip, while hand-written ":http" also works.
        loadOptionalBuilderUnderAlias("ai.mindconnect.workflow.dsl.puml.spi.HttpDslStepBuilder", "httpcall");
        loadOptionalBuilder("ai.mindconnect.workflow.dsl.puml.spi.HttpDslStepBuilder");

        ServiceLoader.load(DslStepBuilder.class).forEach(this::register);
    }

    /** Replaces any existing builder with the same type name. */
    public void register(DslStepBuilder builder) {
        builders.put(builder.typeName().toLowerCase(Locale.ROOT), builder);
    }

    public Optional<DslStepBuilder> find(String typeName) {
        return Optional.ofNullable(builders.get(typeName.toLowerCase(Locale.ROOT)));
    }

    /** {@code null} when no builder is registered for the type. */
    public StepData buildOrNull(String typeName, String stepName, Map<String, String> props) {
        return find(typeName).map(b -> b.build(stepName, props)).orElse(null);
    }

    private void loadOptionalBuilder(String className) {
        try {
            Class<?> cls = Class.forName(className);
            DslStepBuilder builder = (DslStepBuilder) cls.getDeclaredConstructor().newInstance();
            register(builder);
        } catch (ClassNotFoundException ignored) {
            // not on the classpath
        } catch (Exception e) {
            // a builder that cannot be made is skipped
        }
    }

    /** Registers under {@code alias} instead of the builder's own {@code typeName()}. */
    private void loadOptionalBuilderUnderAlias(String className, String alias) {
        try {
            Class<?> cls = Class.forName(className);
            DslStepBuilder builder = (DslStepBuilder) cls.getDeclaredConstructor().newInstance();
            builders.put(alias.toLowerCase(Locale.ROOT), builder);
        } catch (ClassNotFoundException ignored) {
        } catch (Exception e) {
        }
    }
}
