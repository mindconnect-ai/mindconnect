package ai.mindconnect.agent.starter.scripted;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.llm.model.scripted.ScriptedModelPlugin;
import ai.mindconnect.plugin.Plugin;

class ScriptedModelAutoConfigurationTest {

    @Test
    void the_provider_is_offered_only_when_switched_on() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ScriptedModelAutoConfiguration.class));

        runner.run(context -> assertThat(context).doesNotHaveBean(Plugin.class));
        runner.withPropertyValues("mindconnect.llm.scripted.enabled=true").run(context ->
                assertThat(context.getBean(Plugin.class)).isInstanceOf(ScriptedModelPlugin.class));
    }
}
