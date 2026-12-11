package ai.mindconnect.agent.starter.session;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;

/** A follower that writes down each rename and delete it is told, as the grants would follow. */
final class RecordingAccessGrantFollower implements AccessGrantFollower {

    final List<String> told = new CopyOnWriteArrayList<>();

    @Override
    public void renamed(AccessResource from, AccessResource to) {
        told.add("renamed " + from + " to " + to);
    }

    @Override
    public void deleted(AccessResource what) {
        told.add("deleted " + what);
    }
}
