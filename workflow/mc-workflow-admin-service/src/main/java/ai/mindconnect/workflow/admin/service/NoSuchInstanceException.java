package ai.mindconnect.workflow.admin.service;

import ai.mindconnect.common.NotFoundException;

/** The suspension is gone — already resumed, or discarded. */
public class NoSuchInstanceException extends NotFoundException {
    public NoSuchInstanceException(String instanceId) {
        super("No suspended run '" + instanceId + "' — it may already have been resumed.");
    }
}
