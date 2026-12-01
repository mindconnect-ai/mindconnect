package ai.mindconnect.agent.plugin.review;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin.ReviewFinished;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin.ReviewStarted;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin.Verdict;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.SessionEvent;

class ReviewEventTest {

    private static final SessionId SESSION = SessionId.of("s1");

    @Test
    void aReviewIsToldUnderTheKindsAndKeysItAlwaysHad_andReadBackTyped() {
        SessionEvent started = SessionEvent.of(SESSION, Optional.empty(), Optional.empty(), new ReviewStarted("critic"));
        SessionEvent finished = SessionEvent.of(SESSION, Optional.empty(), Optional.empty(),
                new ReviewFinished("critic", Verdict.MODIFIED));

        assertThat(started.kind()).isEqualTo("review.started");
        assertThat(started.details()).isEqualTo(Map.of("reviewer", "critic"));
        assertThat(finished.kind()).isEqualTo("review.finished");
        assertThat(finished.details()).isEqualTo(Map.of("reviewer", "critic", "verdict", "MODIFIED"));
        assertThat(started.as(ResponseReviewPlugin.REVIEW_STARTED)).contains(new ReviewStarted("critic"));
        assertThat(started.as(ResponseReviewPlugin.REVIEW_FINISHED)).isEmpty();
        assertThat(finished.as(ResponseReviewPlugin.REVIEW_FINISHED))
                .contains(new ReviewFinished("critic", Verdict.MODIFIED));
    }

    @Test
    void aVerdictThisVersionDoesNotKnowReadsAsFailed() {
        SessionEvent stored = new SessionEvent("review.finished", SESSION, Optional.empty(), Optional.empty(),
                Map.of("reviewer", "critic", "verdict", "SHRUGGED"));

        assertThat(stored.as(ResponseReviewPlugin.REVIEW_FINISHED)).contains(new ReviewFinished("critic", Verdict.FAILED));
    }

    @Test
    void aTitleIsToldAsSessionTitle_andReadBackTyped() {
        SessionEvent found = SessionEvent.of(SESSION, Optional.empty(), Optional.empty(),
                new SessionTitleGeneratorPlugin.TitleFound("Owls at night"));

        assertThat(found.kind()).isEqualTo("session.title");
        assertThat(found.details()).isEqualTo(Map.of("title", "Owls at night"));
        assertThat(found.as(SessionTitleGeneratorPlugin.TITLE_FOUND))
                .contains(new SessionTitleGeneratorPlugin.TitleFound("Owls at night"));
    }
}
