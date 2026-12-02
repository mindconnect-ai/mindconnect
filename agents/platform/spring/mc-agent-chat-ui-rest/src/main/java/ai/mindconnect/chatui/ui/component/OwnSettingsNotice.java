package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.ui.model.UiToast;

import java.util.Optional;

/**
 * The toast that tells the user a chat which followed a stored agent now runs
 * on a copy of its own, since nothing else says that later changes of the
 * agent no longer reach it.
 */
public final class OwnSettingsNotice {

    public static final String TITLE = "Own settings";

    private OwnSettingsNotice() {
    }

    /** Only at the change from following an agent to settings of its own. */
    public static Optional<UiToast> of(Optional<SessionAgent> before, Optional<SessionAgent> after) {
        if (!(before.orElse(null) instanceof SessionAgent.Ref)
                || !(after.orElse(null) instanceof SessionAgent.Own own)) {
            return Optional.empty();
        }
        return Optional.of(UiToast.info("This chat now has its own settings and no longer follows changes to the agent “"
                + own.definition().name() + "”.").title(TITLE));
    }
}
