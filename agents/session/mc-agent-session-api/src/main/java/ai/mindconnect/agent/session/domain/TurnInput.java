package ai.mindconnect.agent.session.domain;


/** What someone wants a turn for, before the turn exists. */
public record TurnInput(Session session, TurnRequest request) { }
