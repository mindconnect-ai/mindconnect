package ai.mindconnect.mcp.export.domain;

/** Where the tools of an export work on disk. */
public enum McpExportWorkspace {

    /** Nowhere: the export is for tools that need no directory. */
    NONE,

    /** A directory of the caller's own, kept between calls. */
    PER_USER,

    /** One directory for every caller of the export. */
    SHARED
}
