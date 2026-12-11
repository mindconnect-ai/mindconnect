package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.VectorStoreRoutes;
import ai.mindconnect.adminui.ui.service.VectorStoreUiService;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/** The vector stores overview and the stores over HTTP; {@link VectorStoreUiService} does the work. */
@RestController
@RequestMapping(VectorStoreRoutes.PAGE)
public class VectorStoreUiController {

    private final VectorStoreUiService service;

    public VectorStoreUiController(VectorStoreUiService service) {
        this.service = service;
    }

    @GetMapping
    public UiPage list() {
        return service.list();
    }

    @GetMapping(VectorStoreRoutes.HEADER)
    public UiPatch headerPatch(@RequestParam(required = false) String tab) {
        return service.header(tab);
    }

    @GetMapping(VectorStoreRoutes.NEW_STORE)
    public UiPage newStore() {
        return service.newStore();
    }

    @PostMapping(VectorStoreRoutes.STORES)
    public UiPage createStore(@RequestBody Map<String, Object> raw) {
        return service.createStore(raw);
    }

    @GetMapping(VectorStoreRoutes.STORE)
    public UiPage storeDetail(@PathVariable String name,
                              @RequestParam(required = false) String tab,
                              @RequestParam(required = false) String entry) {
        return service.detail(name, tab, entry);
    }

    @GetMapping(VectorStoreRoutes.ENTRIES_TABLE)
    public UiPatch entriesPage(@PathVariable String name,
                               @RequestParam(required = false) String q,
                               @RequestParam(required = false) Integer page) {
        return service.entriesPage(name, q, page);
    }

    @PostMapping(VectorStoreRoutes.SEARCH_ENTRIES)
    public UiPatch searchEntries(@PathVariable String name, @RequestBody Map<String, Object> raw) {
        return service.searchEntries(name, raw);
    }

    @GetMapping(VectorStoreRoutes.CHUNKS_TABLE)
    public UiPatch chunksPage(@PathVariable String name,
                              @RequestParam(required = false) String q,
                              @RequestParam(required = false) String entry,
                              @RequestParam(required = false) Integer page) {
        return service.chunksPage(name, q, entry, page);
    }

    @PostMapping(VectorStoreRoutes.SEARCH_CHUNKS)
    public UiPatch searchChunks(@PathVariable String name, @RequestBody Map<String, Object> raw) {
        return service.searchChunks(name, raw);
    }

    /** The multipart files go on as their names, content types and a way to open their bytes. */
    @PostMapping(VectorStoreRoutes.UPLOAD)
    public UiPage upload(@PathVariable String name, @RequestParam("vs-upload") List<MultipartFile> files) {
        return service.upload(name, files.stream().map(MultipartFile::getOriginalFilename).toList(),
                files.stream().map(MultipartFile::getContentType).toList(),
                files.stream().<Callable<InputStream>>map(file -> file::getInputStream).toList());
    }

    @PostMapping(VectorStoreRoutes.SEARCH)
    public UiPage search(@PathVariable String name, @RequestBody Map<String, Object> raw) {
        return service.search(name, raw);
    }

    @DeleteMapping(VectorStoreRoutes.STORE_FILES)
    public UiPage deleteFile(@PathVariable String name, @RequestParam("file") String fileId) {
        return service.deleteFile(name, fileId);
    }

    @DeleteMapping(VectorStoreRoutes.STORE)
    public UiPage deleteStore(@PathVariable String name) {
        return service.deleteStore(name);
    }
}
