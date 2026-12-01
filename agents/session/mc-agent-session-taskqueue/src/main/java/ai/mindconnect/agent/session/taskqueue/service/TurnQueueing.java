package ai.mindconnect.agent.session.taskqueue.service;

/** What puts a session's turns and answers on the queue; the plugin builds it once for everyone who needs it. */
record TurnQueueing(TurnTaskMapper turnTaskMapper, SessionTurnOrder order,
                    InterruptionAnswerDispatcher answerDispatcher) {
}
