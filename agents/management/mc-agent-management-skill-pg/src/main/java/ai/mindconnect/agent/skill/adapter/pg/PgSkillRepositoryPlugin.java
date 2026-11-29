package ai.mindconnect.agent.skill.adapter.pg;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** Stored skills in the Postgres database the {@link Sql} works on, created on first use. */
public final class PgSkillRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "skill-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(SkillRepository.class,
                () -> new PgSkillRepository(registry.get(Sql.class), registry.get(ScopeSupplier.class)).initSchema());
    }
}
