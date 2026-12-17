package ai.mindconnect.agent.migration.keys;

import java.util.Set;

import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The stored sessions, their messages and steering, managed agents, skills and workflow definitions of the namespace
 * the current call works in, and the tasks of the installation's queue and the tools its users keep, read and written as they lie, without
 * their records: a migration rewrites keys the records no longer read.
 *
 * <p>Tasks and the tools users keep are no namespace's: a run reaches all of them, whichever namespace it runs
 * in. A migration that rewrites them is
 * {@linkplain ai.mindconnect.agent.migration.Migration#installationWide() installation-wide}.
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
        WORKFLOW,
        /** The messages waiting to steer a session: its {@code waiting}, each with its content. */
        STEERING,
        /** A stored skill: its instructions and the tools it names. */
        SKILL,
        /** A tool a user keeps in their own account, of any namespace: the tool it names and its parameters. */
        USER_TOOL,
        /**
         * A task of the installation's queue, of any namespace: its {@code id}, {@code type}, {@code payload}
         * and {@code state}; only the payload and the state are written back.
         */
        TASK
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
