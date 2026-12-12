package ai.mindconnect.agent.management.service;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;

/** A guard that allows everything and writes down each rename and delete it is told, as the grants would follow. */
final class RecordingAccessGuard implements AccessGuard {

    final List<String> told = new CopyOnWriteArrayList<>();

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
    public void renamed(AccessResource from, AccessResource to) {
        told.add("renamed " + from + " to " + to);
    }

    @Override
    public void deleted(AccessResource what) {
        told.add("deleted " + what);
    }
}
