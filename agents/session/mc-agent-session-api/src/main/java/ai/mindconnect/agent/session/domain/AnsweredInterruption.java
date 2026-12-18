package ai.mindconnect.agent.session.domain;

import java.time.Instant;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;

/**
 * A question of a tool call and the answer that counts for it, once it is written onto the
 * question: an approval, an approval for the session, a rejection, a reply in words, or the
 * rejection of the approval's time limit.
 *
 * @param context      the session and the turn whose call asked, a sub-agent's included
 * @param interruption what the call asked: the call, under its tool name, with what it runs with
 * @param answer       the answer as it was given
 * @param answeredBy   the user behind the answer; empty for the time limit's, and for one given on
 *                     nobody's behalf
 * @param timedOut     whether the time limit answered because nobody did
 * @param answeredAt   when the answer was written onto the question
 */
public record AnsweredInterruption(AgentContext context, Interruption interruption, InterruptionAnswer answer,
                                   Optional<UserId> answeredBy, boolean timedOut, Instant answeredAt) { }
