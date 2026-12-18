package ai.mindconnect.agent.session.port.out;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;

import org.junit.jupiter.api.Test;

/** A counter's default name stays the same from run to run: the class, the lambda's class, a proxy's interfaces. */
class TokenCounterTest {

    static final class Words implements TokenCounter {
        @Override
        public int count(String text) {
            return text.split("\\s+").length;
        }
    }

    @Test
    void a_class_is_named_by_its_class_a_lambda_by_the_class_that_defines_it() {
        TokenCounter lambda = text -> 1;

        assertThat(new Words().name()).isEqualTo(Words.class.getName());
        assertThat(lambda.name()).isEqualTo(TokenCounterTest.class.getName());
    }

    @Test
    void a_proxy_is_named_by_its_interfaces_not_by_the_generated_class() {
        TokenCounter proxy = (TokenCounter) Proxy.newProxyInstance(TokenCounter.class.getClassLoader(),
                new Class<?>[] {TokenCounter.class}, (self, method, args) -> method.isDefault()
                        ? java.lang.reflect.InvocationHandler.invokeDefault(self, method, args) : 7);

        assertThat(proxy.name()).isEqualTo("proxy:" + TokenCounter.class.getName())
                .doesNotContain("$Proxy").doesNotContain("jdk.proxy");
        assertThat(proxy.count("any")).isEqualTo(7);
    }
}
