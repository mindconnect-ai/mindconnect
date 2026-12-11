package ai.mindconnect.agent.admin.ui.service;

import java.io.InputStream;

/**
 * A file as an answer hands it out: its name, its content type, its length ({@code -1} when the answer gives none),
 * whether a browser should show it rather than save it, and its bytes, open until the answer is written.
 */
public record FileDownload(String name, String contentType, long size, boolean inline, InputStream content) {
}
