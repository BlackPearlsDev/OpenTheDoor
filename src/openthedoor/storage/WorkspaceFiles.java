package openthedoor.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** All project paths are derived from canonical identifiers, never from project names. */
final class WorkspaceFiles implements AutoCloseable {
    private static final String DB = "project.sqlite";
    private static final List<String> SUFFIXES = List.of("-wal", "-shm", "-journal", "");
    final Path root;
    private final Path projects;
    private final Path temp;
    private final FileChannel channel;
    private final FileLock lock;

    WorkspaceFiles(Path selected) throws IOException {
        root = selected.toAbsolutePath().normalize();
        if (root.getParent() == null) throw new IOException("Choose a workspace folder");
        createDirectory(root);
        projects = createDirectory(root.resolve("projects"));
        temp = createDirectory(root.resolve("tmp"));
        createDirectory(root.resolve("exports"));
        createDirectory(root.resolve("backups"));
        createDirectory(root.resolve("reports"));
        var file = root.resolve(".openthedoor.lock");
        rejectLinks(file);
        channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        try {
            lock = channel.tryLock();
            if (lock == null) throw new IOException("Workspace already open");
        } catch (IOException | OverlappingFileLockException e) {
            channel.close();
            throw new IOException("Cannot lock workspace", e);
        }
    }

    private static Path createDirectory(Path path) throws IOException {
        rejectLinks(path);
        Files.createDirectories(path);
        return path;
    }

    static void requireLocal(Path file) {
        String path = file.toString();
        if (path.startsWith("\\\\") || path.startsWith("//")) throw new IllegalArgumentException("Expected a local path");
    }

    static void rejectLinks(Path file) throws IOException {
        file = file.toAbsolutePath().normalize();
        requireLocal(file);
        Path path = file.getRoot();
        for (Path child : file) {
            path = path.resolve(child);
            if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) break;
            var attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attrs.isSymbolicLink() || attrs.isOther()) throw new IOException("Links and special paths are not supported");
        }
    }

    static boolean readableArtifact(Path file) {
        try {
            rejectLinks(file);
            return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.isReadable(file);
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean validId(String id) {
        try {
            return id != null && id.length() == 36 && UUID.fromString(id).toString().equals(id);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    void ensureOpen() {
        if (!lock.isValid()) throw new IllegalStateException("Workspace closed");
    }

    List<String> ids() throws IOException {
        ensureOpen();
        rejectLinks(projects);
        List<String> ids = new ArrayList<>();
        try (var dirs = Files.newDirectoryStream(projects)) {
            for (var dir : dirs) {
                String name = dir.getFileName().toString();
                if (validId(name)) ids.add(name);
            }
        }
        return ids;
    }

    Path database(String id) {
        ensureOpen();
        if (!validId(id)) throw new IllegalArgumentException("Invalid project ID");
        return projects.resolve(id).resolve(DB);
    }

    static void existing(Path db) throws SQLException {
        try {
            rejectLinks(db);
            if (!Files.isRegularFile(db, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing project database");
            for (String suffix : SUFFIXES) if (!suffix.isEmpty()) checkSidecar(db.resolveSibling(DB + suffix));
        } catch (IOException e) {
            throw new SQLException("Cannot access project", e);
        }
    }

    // SQLite can delete WAL, SHM and rollback journals when the last connection closes.
    // Check type and presence together. Windows may briefly deny access while deleting.
    private static void checkSidecar(Path side) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                var attrs = Files.readAttributes(side, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!attrs.isRegularFile() || attrs.isSymbolicLink() || attrs.isOther())
                    throw new IOException("Invalid project file");
                return;
            } catch (NoSuchFileException absent) {
                return;
            } catch (AccessDeniedException denied) {
                if (attempt == 4) throw denied;
                try {
                    Thread.sleep(1L << attempt);
                } catch (InterruptedException stop) {
                    Thread.currentThread().interrupt();
                    throw denied;
                }
            }
        }
    }

    @FunctionalInterface interface Initializer { void init(Path target) throws SQLException, IOException; }

    /** Publish only after all initialization, migration and integrity checks succeeded. */
    Path stage(String id, Initializer initializer) throws IOException, SQLException {
        Path target = database(id);
        rejectLinks(projects);
        rejectLinks(temp);
        Path staging = Files.createTempDirectory(temp, "project-");
        boolean published = false;
        try {
            initializer.init(staging.resolve(DB));
            if (!Files.notExists(target.getParent(), LinkOption.NOFOLLOW_LINKS)) {
                throw new FileAlreadyExistsException("Project already exists");
            }
            try {
                Files.move(staging, target.getParent(), StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(staging, target.getParent());
            }
            published = true;
            return target;
        } finally {
            if (!published) {
                // A failed import owns only these newly created files. Never traverse unrelated paths.
                for (String suffix : SUFFIXES) Files.deleteIfExists(staging.resolve(DB + suffix));
                Files.deleteIfExists(staging);
            }
        }
    }

    Path newOutput(Path file, String suffix) throws IOException {
        ensureOpen();
        Path dst = file.toAbsolutePath().normalize();
        if (dst.getParent() == null || dst.startsWith(projects) || dst.startsWith(temp)
                || !dst.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(suffix)) {
            throw new IOException("Invalid export location");
        }
        rejectLinks(dst);
        if (!Files.notExists(dst, LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException("Choose a new file");
        Files.createDirectories(dst.getParent());
        return dst;
    }

    static long used(Path db) throws IOException {
        long size = 0;
        for (String suffix : SUFFIXES) {
            try {
                size += Files.readAttributes(db.resolveSibling(DB + suffix), BasicFileAttributes.class,
                        LinkOption.NOFOLLOW_LINKS).size();
            } catch (NoSuchFileException absent) {
                // WAL and SHM files exist only while needed.
            }
        }
        return size;
    }

    void deleteDatabase(String id) throws IOException, SQLException {
        Path db = database(id);
        existing(db);
        // Refuse to touch any other content, including journals left open by another process.
        try (var entries = Files.list(db.getParent())) {
            if (entries.anyMatch(file -> !file.equals(db))) throw new IOException("Project folder is busy or contains other files");
        }
        Files.delete(db);
        Files.delete(db.getParent());
    }

    @Override public void close() {
        try {
            channel.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
