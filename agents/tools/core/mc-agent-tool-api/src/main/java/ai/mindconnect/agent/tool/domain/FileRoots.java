package ai.mindconnect.agent.tool.domain;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.SessionDirectories;

/**
 * Where a file-rooted tool may go: one base directory — relative paths
 * resolve against it, {@code .} is it — and any number of additional
 * directories reachable by absolute path. A session's working directory
 * and its additional directories, or the configured default alone.
 *
 * <p>The one sandbox check every file tool shares: a path leaves
 * {@link #resolve} either inside one of the roots, normalised, or not at
 * all. {@code ~} and {@code $HOME} at the start of a path stand for the
 * user's home; an absolute path is taken as written, so a path into an
 * additional directory needs no relativising against the base.
 *
 * <p>{@code alias} is another name for the base, if any: an absolute path
 * under it is read as the same path under the base. A workspace that lives
 * elsewhere uses it, so the session directory the prompt names on this
 * machine still reaches the files that are now under {@link #WORKSPACE}.
 */
public record FileRoots(Path base, List<Path> extra, Optional<Path> alias) {

    /** Where a session's working directory appears inside a container that runs its code or commands. */
    public static final Path WORKSPACE = Path.of("/workspace");

    public FileRoots {
        alias = alias.map(other -> other.toAbsolutePath().normalize());
        Path root = base.toAbsolutePath().normalize();
        base = root;
        extra = extra.stream()
                .filter(Objects::nonNull)
                .map(p -> p.toAbsolutePath().normalize())
                .filter(p -> !p.equals(root))
                .distinct()
                .toList();
    }

    /**
     * Where a session's tools may go: its working directory as the base, its additional
     * directories beside it; empty when the session has no working directory, so the caller
     * names the base itself with {@link #basedOn}.
     */
    public static Optional<FileRoots> of(SessionDirectories directories) {
        return directories.workingDirectory()
                .map(working -> basedOn(working, directories.additionalDirectories()));
    }

    /** {@code base} as the base directory, with {@code extra} reachable by absolute path. */
    public static FileRoots basedOn(Path base, List<Path> extra) {
        return new FileRoots(base, extra, Optional.empty());
    }

    /** {@code base} alone. */
    public static FileRoots basedOn(Path base) {
        return basedOn(base, List.of());
    }

    /** These roots, with {@code other} as a second name for the base. */
    public FileRoots withAlias(Path other) {
        return new FileRoots(base, extra, Optional.of(other));
    }

    /** Every root: the base first, then the additional directories. */
    public List<Path> all() {
        List<Path> all = new ArrayList<>();
        all.add(base);
        all.addAll(extra);
        return List.copyOf(all);
    }

    /**
     * The absolute, normalised path {@code raw} names, when it lies inside
     * a root; empty when it does not, or is no path at all. A relative path
     * is relative to the base.
     */
    public Optional<Path> resolve(String raw) {
        if (raw == null) return Optional.empty();
        String s = expandHome(raw.trim());
        if (s.isEmpty()) s = ".";
        Path target;
        try {
            Path asPath = Path.of(s);
            target = (asPath.isAbsolute() ? asPath : base.resolve(asPath)).normalize();
            if (alias.isPresent() && asPath.isAbsolute() && target.startsWith(alias.get())
                    && !target.startsWith(base)) {
                target = base.resolve(alias.get().relativize(target)).normalize();
            }
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
        return contains(target) ? Optional.of(target) : Optional.empty();
    }

    /** Is {@code path} (absolute, normalised) inside one of the roots? */
    public boolean contains(Path path) {
        if (path.startsWith(base)) return true;
        for (Path root : extra) {
            if (path.startsWith(root)) return true;
        }
        return false;
    }

    /** {@code path} as a tool reports it: relative to the base when under it, absolute otherwise. */
    public String display(Path path) {
        if (path.startsWith(base)) {
            String rel = base.relativize(path).toString();
            return rel.isEmpty() ? "." : rel;
        }
        return path.toString();
    }

    /** "/home/me/app (base directory)" or "/home/me/app (base directory; also /home/me/lib, /srv/data)". */
    public String describe() {
        StringBuilder out = new StringBuilder(base.toString()).append(" (base directory");
        for (int i = 0; i < extra.size(); i++) {
            out.append(i == 0 ? "; also " : ", ").append(extra.get(i));
        }
        return out.append(')').toString();
    }

    /** The error a tool returns for a path outside every root. */
    public String outsideError(String raw) {
        return "Error: path is outside the allowed directories (" + describe() + "). Requested: " + raw;
    }

    static String expandHome(String s) {
        String home = System.getProperty("user.home");
        if (home == null || home.isEmpty()) return s;
        if (s.equals("~") || s.equals("$HOME") || s.equals("${HOME}")) return home;
        if (s.startsWith("~/")) return home + s.substring(1);
        if (s.startsWith("$HOME/")) return home + s.substring("$HOME".length());
        if (s.startsWith("${HOME}/")) return home + s.substring("${HOME}".length());
        return s;
    }
}
