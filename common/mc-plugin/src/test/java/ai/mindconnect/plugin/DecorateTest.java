package ai.mindconnect.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

/**
 * A decorated service is the one the registry hands out, whoever provided it and in whatever order: through
 * {@code get}, {@code find}, {@code supplier} and to the factories that ask for it, wrapped once.
 */
class DecorateTest {

    /** A service that says what it is, wrapped or not. */
    interface Greeting {
        String text();
    }

    private final PluginRegistry registry = new DefaultPluginRegistry();

    @Test
    void a_decorator_registered_before_the_service_is_provided_wraps_it() {
        registry.decorate(Greeting.class, inner -> () -> "[" + inner.text() + "]");
        registry.provide(Greeting.class, () -> () -> "hi");

        assertThat(registry.get(Greeting.class).text()).isEqualTo("[hi]");
    }

    @Test
    void a_decorator_registered_after_the_service_was_made_wraps_it_from_then_on() {
        registry.provide(Greeting.class, () -> () -> "hi");
        assertThat(registry.get(Greeting.class).text()).isEqualTo("hi");

        registry.decorate(Greeting.class, inner -> () -> "[" + inner.text() + "]");

        assertThat(registry.get(Greeting.class).text()).isEqualTo("[hi]");
    }

    @Test
    void a_default_and_the_service_provided_in_its_place_are_both_wrapped() {
        registry.decorate(Greeting.class, inner -> () -> "[" + inner.text() + "]");
        registry.provideDefault(Greeting.class, () -> () -> "default");
        assertThat(registry.get(Greeting.class).text()).isEqualTo("[default]");

        registry.provide(Greeting.class, () -> () -> "chosen");

        assertThat(registry.get(Greeting.class).text()).isEqualTo("[chosen]");
    }

    @Test
    void decorators_nest_in_the_order_they_are_registered_the_first_innermost() {
        registry.provide(Greeting.class, () -> () -> "hi");
        registry.decorate(Greeting.class, inner -> () -> "(" + inner.text() + ")");
        registry.decorate(Greeting.class, inner -> () -> "[" + inner.text() + "]");

        assertThat(registry.get(Greeting.class).text()).isEqualTo("[(hi)]");
    }

    @Test
    void find_supplier_and_a_dependent_factory_see_the_decorated_service() {
        registry.decorate(Greeting.class, inner -> () -> "[" + inner.text() + "]");
        registry.provide(Greeting.class, () -> () -> "hi");
        registry.provide(StringBuilder.class, () -> new StringBuilder(registry.get(Greeting.class).text()));
        Supplier<Greeting> later = registry.supplier(Greeting.class);

        assertThat(registry.find(Greeting.class)).get().extracting(Greeting::text).isEqualTo("[hi]");
        assertThat(later.get().text()).isEqualTo("[hi]");
        assertThat(registry.get(StringBuilder.class).toString()).isEqualTo("[hi]");
    }

    @Test
    void the_service_is_wrapped_once_however_often_it_is_asked_for() {
        AtomicInteger wrapped = new AtomicInteger();
        registry.provide(Greeting.class, () -> () -> "hi");
        registry.decorate(Greeting.class, inner -> {
            wrapped.incrementAndGet();
            return () -> "[" + inner.text() + "]";
        });

        Greeting first = registry.get(Greeting.class);

        assertThat(registry.get(Greeting.class)).isSameAs(first);
        assertThat(registry.find(Greeting.class)).containsSame(first);
        assertThat(wrapped).hasValue(1);
    }

    @Test
    void decorating_a_type_nobody_provides_provides_nothing() {
        registry.decorate(Greeting.class, inner -> () -> "[" + inner.text() + "]");

        assertThat(registry.provides(Greeting.class)).isFalse();
        assertThat(registry.find(Greeting.class)).isEmpty();
    }
}
