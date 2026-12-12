package ai.mindconnect.agent.migration.keys;

import java.util.Set;

import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The stored sessions, their messages, managed agents and workflow definitions of the namespace the
 * current call works in, read and written as they lie, without their records: a migration rewrites keys the
 * records no longer read.
 */
public interface StoredDocuments {

    /** What is stored. */
    enum Kind {
        /** A session: its metadata and the agent it runs on. */
        SESSION,
        /** A message of a session, as {@code TurnMessageConverter} writes it: its content and calls. */
        MESSAGE,
        /** A managed agent: its definition and what an operator keeps beside it. */
        MANAGED_AGENT,
        /** A workflow definition: the workflow and its steps. */
        WORKFLOW
    }

    /** A change to one document, made in place. */
    @FunctionalInterface
    interface Change {
        /** @return whether it changed anything; only a changed document is written back */
        boolean apply(ObjectNode document);
    }

    /**
     * Applies {@code change} to each document of {@code kind} whose text names one of {@code keys}
     * (a document that names none is left unread) and writes back those it changed.
     *
     * @return how many documents were written
     */
    int rewrite(Kind kind, Set<String> keys, Change change);

    /** Where nothing is stored. */
    static StoredDocuments none() {
        return (kind, keys, change) -> 0;
    }
}
