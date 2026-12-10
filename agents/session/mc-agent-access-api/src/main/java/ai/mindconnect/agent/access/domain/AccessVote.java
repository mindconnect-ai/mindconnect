package ai.mindconnect.agent.access.domain;

/** What one rule says about one question: the first rule that does not {@link #ABSTAIN} decides it. */
public enum AccessVote {

    ALLOW,

    DENY,

    /** The rule has nothing to say: the next one is asked, and where none decides, the answer is no. */
    ABSTAIN
}
