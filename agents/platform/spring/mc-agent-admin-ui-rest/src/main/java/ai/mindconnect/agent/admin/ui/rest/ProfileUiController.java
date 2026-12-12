package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.admin.ui.profile.ProfileNamespaceUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.ui.model.UiPage;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * What of the profile needs the web layer: the page, which shows the name and address the sign-in gave, and leaving
 * or deleting a namespace, which may enter another one into the browser session (see {@link NamespaceUiController}).
 * {@link ProfileUiService} and {@link ProfileNamespaceUiService} decide; the rest of the profile is theirs and
 * the other UI services'.
 */
@RestController
@RequestMapping(ProfileUiService.API)
public class ProfileUiController {

    private final ProfileUiService profileUiService;
    private final ProfileNamespaceUiService profileNamespaceUiService;

    public ProfileUiController(ProfileUiService profileUiService,
                               ProfileNamespaceUiService profileNamespaceUiService) {
        this.profileUiService = profileUiService;
        this.profileNamespaceUiService = profileNamespaceUiService;
    }

    /**
     * @param section   the tab to open, {@code connections} for one; null for the first
     * @param connected what a sign-in at a provider came back with, shown as a toast; null for none
     */
    @GetMapping
    public UiPage profile(@CurrentUser UserId id, @AuthenticationPrincipal OidcUser principal,
                          @RequestParam(required = false) String section,
                          @RequestParam(required = false) String connected) {
        return profileUiService.page(id, principal == null ? null : principal.getFullName(),
                principal == null ? null : principal.getEmail(), section, connected);
    }

    @PostMapping("/namespaces/{id}/leave")
    public ResponseEntity<Object> leave(@CurrentUser UserId me, @PathVariable("id") String id,
                                        HttpServletRequest request) {
        return NamespaceUiController.answer(request, profileNamespaceUiService.leave(me, id));
    }

    @DeleteMapping("/namespaces/{id}")
    public ResponseEntity<Object> delete(@CurrentUser UserId me, @PathVariable("id") String id,
                                         HttpServletRequest request) {
        return NamespaceUiController.answer(request, profileNamespaceUiService.delete(me, id));
    }
}
