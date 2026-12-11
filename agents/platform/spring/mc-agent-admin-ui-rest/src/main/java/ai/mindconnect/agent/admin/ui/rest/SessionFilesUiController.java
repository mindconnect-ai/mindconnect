package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.service.FileDownload;
import ai.mindconnect.agent.admin.ui.service.SessionFileUiService;
import ai.mindconnect.agent.management.directory.SessionFileBrowser;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * A file of the session's Files dialog and a folder as a zip over HTTP; {@link SessionFileUiService} does the work,
 * and its endpoints answer the rest of the dialog. Controllers because a file is shown inline and never sniffed,
 * and a zip too large is refused with 413 and the reason, which an endpoint's file answer cannot say.
 */
@RestController
@RequestMapping(SessionFileUiService.API)
public class SessionFilesUiController {

    private final SessionFileUiService service;

    public SessionFilesUiController(SessionFileUiService service) {
        this.service = service;
    }

    /** The file's bytes with its length, type and disposition, never sniffed. */
    @GetMapping("/content")
    public ResponseEntity<InputStreamResource> content(@PathVariable("sessionId") String sessionIdValue,
                                                       @RequestParam("root") String root,
                                                       @RequestParam("path") String path,
                                                       @RequestParam(value = "download", defaultValue = "false") boolean download)
            throws IOException {
        FileDownload file = service.content(sessionIdValue, root, path, download);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentLength(file.size());
        headers.set("X-Content-Type-Options", "nosniff");
        headers.setContentType(MediaType.parseMediaType(file.contentType()));
        headers.setContentDisposition((file.inline() ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(file.name(), StandardCharsets.UTF_8).build());
        return ResponseEntity.ok().headers(headers).body(new InputStreamResource(file.content()));
    }

    /**
     * The zip written straight to the response on the request's own thread; a missing folder and one too large are
     * answered as errors of the servlet container.
     */
    @GetMapping("/zip")
    public void zip(@PathVariable("sessionId") String sessionIdValue,
                    @RequestParam("root") String root,
                    @RequestParam(value = "path", defaultValue = "") String path,
                    HttpServletResponse response) throws IOException {
        Optional<SessionFileBrowser.Archive> archive = service.zip(sessionIdValue, root, path);
        if (archive.isEmpty()) {
            response.sendError(HttpStatus.NOT_FOUND.value());
            return;
        }
        if (archive.get().tooLarge()) {
            response.sendError(HttpStatus.PAYLOAD_TOO_LARGE.value(), SessionFileUiService.ZIP_TOO_LARGE);
            return;
        }
        response.setContentType("application/zip");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(archive.get().name(), StandardCharsets.UTF_8).build().toString());
        archive.get().writeTo(response.getOutputStream());
        response.flushBuffer();
    }
}
