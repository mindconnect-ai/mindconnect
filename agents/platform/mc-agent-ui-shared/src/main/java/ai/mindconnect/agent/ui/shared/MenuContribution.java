package ai.mindconnect.agent.ui.shared;

import java.util.List;

import ai.mindconnect.ui.model.UiMenuItem;

/**
 * A module's entries in a host's menu. The entries are top-level links and groups; groups with the same id from
 * different contributions merge. The entry whose id is {@link #id()} is the contribution's slot: when the
 * contribution reports a change, the host draws that entry again, the way it drew it first, and replaces it on
 * every open page. The contribution only says that something changed; it knows neither the stream nor the layout.
 */
public interface MenuContribution {

    String id();

    List<UiMenuItem> items(MenuRequest request);

    default LiveSubscription watch(MenuRequest request, Runnable changed) {
        return LiveSubscription.NONE;
    }
}
