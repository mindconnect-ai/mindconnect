package ai.mindconnect.extension.adapter.pg;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.extension.domain.ExtensionActivation;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.jdbc.Sql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PgExtensionActivationRepositoryTest {

    private static final ExtensionId ACME = ExtensionId.of("acme-crm");

    private PgExtensionActivationRepository acme;
    private PgExtensionActivationRepository other;

    @BeforeEach
    void setUp() {
        Sql sql = Sql.of(TestDb.require());
        sql.execute("DROP TABLE IF EXISTS mc_extension_activation");
        acme = new PgExtensionActivationRepository(sql, ScopeSupplier.withHome(new Namespace("acme"))).initSchema();
        other = new PgExtensionActivationRepository(sql, ScopeSupplier.withHome(new Namespace("other"))).initSchema();
    }

    @Test
    void a_decision_is_stored_per_namespace() {
        acme.save(ExtensionActivation.of(ACME, false, UserId.of("david")));

        assertThat(acme.findById(ACME)).isPresent().get().extracting(ExtensionActivation::enabled).isEqualTo(false);
        assertThat(acme.findById(ACME).orElseThrow().changedBy()).isEqualTo(UserId.of("david"));
        assertThat(other.findById(ACME)).isEmpty();
        assertThat(acme.findAll()).hasSize(1);
    }

    @Test
    void a_later_decision_replaces_the_earlier_one() {
        acme.save(ExtensionActivation.of(ACME, false, null));
        acme.save(ExtensionActivation.of(ACME, true, null));

        assertThat(acme.findById(ACME).orElseThrow().enabled()).isTrue();
        assertThat(acme.findAll()).hasSize(1);
    }

    @Test
    void deleting_forgets_the_decision() {
        acme.save(ExtensionActivation.of(ACME, false, null));
        acme.deleteById(ACME);

        assertThat(acme.findById(ACME)).isEmpty();
        assertThat(acme.findAll()).isEmpty();
    }
}
