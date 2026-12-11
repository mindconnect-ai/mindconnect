package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.route.StoredFileContentRoute;
import ai.mindconnect.agent.admin.ui.service.FileDownload;
import ai.mindconnect.agent.admin.ui.service.StoredFileUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.rest.controller.StoredFileResponse;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * A stored file's download over HTTP; {@link StoredFileUiService} does the work, and its endpoints answer the rest
 * of the files tab. A controller because a content type that does not parse is served as bytes
 * ({@link StoredFileResponse}), where an endpoint's file answer fails.
 */
@RestController
public class StoredFileUiController {

    private final StoredFileUiService service;

    public StoredFileUiController(StoredFileUiService service) {
        this.service = service;
    }

    /** The file as an attachment, as the Files API serves it. */
    @GetMapping(StoredFileContentRoute.PATH)
    public ResponseEntity<InputStreamResource> downloadStoredFile(@PathVariable String id, @CurrentUser UserId user)
            throws IOException {
        FileDownload file = service.download(id, user);
        return StoredFileResponse.ok(file.name(), file.contentType(), file.inline())
                .body(new InputStreamResource(file.content()));
    }
}
