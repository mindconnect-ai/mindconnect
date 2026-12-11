package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.VectorStoreRoutes;
import ai.mindconnect.adminui.ui.service.FileDownload;
import ai.mindconnect.adminui.ui.service.StoredFileUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.agentrest.controller.StoredFileResponse;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.Callable;

/** The files tab of the vector stores screen over HTTP; {@link StoredFileUiService} does the work. */
@RestController
@RequestMapping(VectorStoreRoutes.FILES)
public class StoredFileUiController {

    private final StoredFileUiService service;

    public StoredFileUiController(StoredFileUiService service) {
        this.service = service;
    }

    /** The multipart files go on as their names, content types and a way to open their bytes. */
    @PostMapping(value = VectorStoreRoutes.FILE_UPLOAD, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public UiPage uploadFiles(@RequestParam("vs-files-upload") List<MultipartFile> uploads,
                              @CurrentUser UserId user) {
        return service.upload(uploads.stream().map(MultipartFile::getOriginalFilename).toList(),
                uploads.stream().map(MultipartFile::getContentType).toList(),
                uploads.stream().<Callable<InputStream>>map(upload -> upload::getInputStream).toList(), user);
    }

    /** The file as an attachment, as the Files API serves it. */
    @GetMapping(VectorStoreRoutes.FILE_CONTENT)
    public ResponseEntity<InputStreamResource> downloadStoredFile(@PathVariable String id, @CurrentUser UserId user)
            throws IOException {
        FileDownload file = service.download(id, user);
        return StoredFileResponse.ok(file.name(), file.contentType(), file.inline())
                .body(new InputStreamResource(file.content()));
    }

    @GetMapping(VectorStoreRoutes.FILE_USAGE)
    public UiPatch fileUsage(@PathVariable String id, @CurrentUser UserId user) {
        return service.usage(id, user);
    }

    @DeleteMapping(VectorStoreRoutes.FILE)
    public UiPage deleteStoredFile(@PathVariable String id, @CurrentUser UserId user) throws IOException {
        return service.delete(id, user);
    }
}
