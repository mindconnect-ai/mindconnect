package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.namespace.domain.AccessGrant;

/**
 * A guard that allows everything and writes down each rename and delete it is told, as the grants would follow,
 * and apart from them each change it is told for the audit.
 */
final class RecordingAccessGuard implements AccessGuard, AccessGrantFollower {

    final List<String> told = new CopyOnWriteArrayList<>();
    final List<String> audited = new CopyOnWriteArrayList<>();

    @Override
    public boolean allows(AccessAction action, AccessResource what) {
        return true;
    }

    @Override
    public boolean allows(UserId user, AccessAction action, AccessResource what) {
        return true;
    }

    @Override
    public void require(AccessAction action, AccessResource what) {
    }

    @Override
    public void onRenamed(AccessResource from, AccessResource to) {
        told.add("renamed " + from + " to " + to);
    }

    @Override
    public void onDeleted(AccessResource what) {
        told.add("deleted " + what);
    }

    @Override
    public void onChanged(AccessResource what, String change) {
        audited.add(AccessGrant.nameOf(what) + " " + change);
    }
}
