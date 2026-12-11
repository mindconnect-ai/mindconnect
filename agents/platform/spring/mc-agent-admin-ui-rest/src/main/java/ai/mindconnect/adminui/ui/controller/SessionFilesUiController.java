package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.SessionFileRoutes;
import ai.mindconnect.adminui.ui.service.FileDownload;
import ai.mindconnect.adminui.ui.service.SessionFileUiService;
import ai.mindconnect.agent.management.directory.SessionFileBrowser;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

/** The session's Files dialog over HTTP; {@link SessionFileUiService} does the work. */
@RestController
@RequestMapping(SessionFileRoutes.API)
public class SessionFilesUiController {

    private final SessionFileUiService service;

    public SessionFilesUiController(SessionFileUiService service) {
        this.service = service;
    }

    /** A page or a dialog patch. */
    @GetMapping
    public Object browse(@PathVariable("sessionId") String sessionIdValue,
                         @RequestParam(value = "dialog", defaultValue = "false") boolean dialog) {
        return service.browse(sessionIdValue, dialog);
    }

    @GetMapping(SessionFileRoutes.FOLDER)
    public UiPatch folder(@PathVariable("sessionId") String sessionIdValue,
                          @RequestParam("root") String root,
                          @RequestParam(value = "path", defaultValue = "") String path) {
        return service.folder(sessionIdValue, root, path);
    }

    /** The file's bytes with its length, type and disposition, never sniffed. */
    @GetMapping(SessionFileRoutes.CONTENT)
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

    @GetMapping(SessionFileRoutes.VIEW)
    public UiPatch view(@PathVariable("sessionId") String sessionIdValue,
                        @RequestParam("root") String root,
                        @RequestParam("path") String path) throws IOException {
        return service.view(sessionIdValue, root, path);
    }

    @PostMapping(SessionFileRoutes.SAVE)
    public UiPatch save(@PathVariable("sessionId") String sessionIdValue,
                        @RequestParam("root") String root,
                        @RequestParam("path") String path,
                        @RequestBody Map<String, Object> raw) throws IOException {
        return service.save(sessionIdValue, root, path, raw);
    }

    @PostMapping(SessionFileRoutes.DELETE)
    public UiPatch delete(@PathVariable("sessionId") String sessionIdValue,
                          @RequestParam("root") String root,
                          @RequestParam("path") String path) throws IOException {
        return service.delete(sessionIdValue, root, path);
    }

    /**
     * The zip written straight to the response on the request's own thread; a missing folder and one too large are
     * answered as errors of the servlet container.
     */
    @GetMapping(SessionFileRoutes.ZIP)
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
