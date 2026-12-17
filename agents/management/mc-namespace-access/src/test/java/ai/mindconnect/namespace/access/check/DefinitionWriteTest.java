package ai.mindconnect.namespace.access.check;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;

/**
 * One write of a definition: managing it is asked first, as stored or as new, a rename and a delete are told to
 * the follower, and every write is reported to the audit; a refused write writes, tells and reports nothing.
 */
class DefinitionWriteTest {

    private static final AccessResource.Agent HELPER = AccessResource.Agent.of("helper");
    private static final AccessResource.Agent ASSISTANT = AccessResource.Agent.of("assistant");

    private final RecordingAccessGuard guard = new RecordingAccessGuard();
    private final DefinitionWrite write = new DefinitionWrite(guard, guard);
    private final List<String> written = new ArrayList<>();

    @Test
    void creating_changing_renaming_copying_and_deleting_are_reported_and_a_rename_and_a_delete_told() {
        write.save(Optional.empty(), HELPER, () -> written.add("created"));
        write.save(Optional.of(HELPER), HELPER, () -> written.add("changed"));
        write.update(Optional.of(HELPER), () -> "assistant", AccessResource.Agent::of);
        write.copy(Optional.of(ASSISTANT), () -> "assistant-copy", AccessResource.Agent::of);
        write.delete(Optional.of(ASSISTANT), () -> written.add("deleted"));

        assertThat(guard.audited).containsExactly("helper created", "helper changed", "assistant renamed from helper",
                "assistant-copy created as a copy of assistant", "assistant deleted");
        assertThat(guard.told).containsExactly("renamed " + HELPER + " to " + ASSISTANT, "deleted " + ASSISTANT);
        assertThat(written).containsExactly("created", "changed", "deleted");
    }

    @Test
    void a_delete_by_name_is_asked_whether_or_not_there_is_one_and_told_only_where_one_went() {
        assertThat(write.delete(AccessResource.Workflow.of("payroll"), () -> false)).isFalse();
        assertThat(write.delete(AccessResource.Workflow.of("payroll"), () -> true)).isTrue();

        assertThat(guard.audited).containsExactly("payroll deleted");
    }

    @Test
    void a_part_takes_managing_its_owner_and_is_reported_as_a_change_of_the_owner() {
        write.part(AccessResource.LlmConfig.of("opus"), "price saved", () -> written.add("price"));

        assertThat(guard.audited).containsExactly("opus price saved");
    }

    @Test
    void a_stored_definition_is_asked_about_as_stored_and_a_refusal_writes_tells_and_reports_nothing() {
        List<AccessResource> asked = new ArrayList<>();
        AccessGuard managesNothing = new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return false;
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return false;
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
                asked.add(what);
                throw new AccessDeniedException(AccessPrincipal.of(Scope.local()), action, what);
            }
        };
        AccessGrantFollower reporting = new AccessGrantFollower() {
            @Override
            public void onRenamed(AccessResource from, AccessResource to) {
                written.add("told");
            }

            @Override
            public void onDeleted(AccessResource what) {
                written.add("told");
            }

            @Override
            public void onChanged(AccessResource what, String change) {
                written.add("reported");
            }
        };
        DefinitionWrite refused = new DefinitionWrite(managesNothing, reporting);

        assertThatThrownBy(() -> refused.save(Optional.of(HELPER), ASSISTANT, () -> written.add("saved")))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> refused.delete(Optional.of(HELPER), () -> written.add("deleted")))
                .isInstanceOf(AccessDeniedException.class);

        assertThat(asked).containsExactly(HELPER, HELPER);
        assertThat(written).isEmpty();
    }
}
