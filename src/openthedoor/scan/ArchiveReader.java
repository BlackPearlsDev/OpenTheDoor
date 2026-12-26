package openthedoor.scan;

import java.io.BufferedInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/** Reads local headers sequentially. No filenames from the archive are resolved on disk. */
final class ArchiveReader {
    @FunctionalInterface
    interface Visitor {
        void visit(String source, InputStream data) throws IOException;
    }

    interface Inspection extends Visitor {
        InputStream wrap(String path,InputStream input,boolean archive);
        void finish(String path,long compressed,java.util.List<String> children) throws IOException;
    }

    private final ScanLimits limits;
    private final Visitor visitor;
    private int entries;
    private long expandedBytes;
    private long pathCharacters;

    ArchiveReader(ScanLimits limits, Visitor visitor) {
        this.limits = limits;
        this.visitor = visitor;
    }

    int entries() { return entries; }
    long expandedBytes() { return expandedBytes; }

    java.util.List<String> read(InputStream source) throws IOException {
        return readArchive(new MeteredInput(source, true), "", 0);
    }

    private java.util.List<String> readArchive(InputStream input, String prefix, int depth) throws IOException {
        var children=new java.util.LinkedHashSet<String>();
        Inspection observer=visitor instanceof Inspection i ? i : null;
        if (depth > limits.maxDepth()) throw new ZipException("Nested archive depth limit exceeded");
        ArchiveTail tail = new ArchiveTail(input);
        int localEntries = 0;
        try (ZipInputStream zip = new ZipInputStream(tail)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > limits.maxEntries()) throw new ZipException("Archive entry count limit exceeded");
                localEntries++;
                String name = checkedName(entry.getName());
                if (!children.add(name) && !entry.isDirectory()) throw new ZipException("Duplicate archive entry");
                String path = prefix + name;
                pathCharacters+=path.length();
                if (pathCharacters>8_000_000) throw new ZipException("Archive path budget exceeded");
                if (path.equals("@") && observer!=null) throw new ZipException("Ambiguous root path");
                BufferedInputStream data = new BufferedInputStream(new MeteredInput(zip, false));
                if (entry.isDirectory()) {
                    if (data.read() != -1) throw new ZipException("Data found in directory entry");
                } else {
                    boolean archive=isArchive(data);
                    InputStream stream=observer==null ? data : observer.wrap(path,data,archive);
                    java.util.List<String> names=java.util.List.of();
                    if (archive) names=readArchive(stream,path+"!/",depth+1);
                    else visitor.visit(path,stream);
                    // Never let getNextEntry inflate unread bytes outside the meter and digest.
                    stream.transferTo(OutputStream.nullOutputStream());
                    if (observer!=null) observer.finish(path,entry.getCompressedSize(),names);
                }
            }
            // Read the central directory and any APK signing block through the same meter.
            tail.transferTo(OutputStream.nullOutputStream());
            tail.checkDirectory(localEntries);
            return java.util.List.copyOf(children);
        } catch (IllegalArgumentException ex) {
            throw new IOException("Malformed ZIP entry", ex);
        }
    }

    static boolean isArchive(BufferedInputStream data) throws IOException {
        data.mark(4);
        int first = data.read(), second = data.read(), third = data.read(), fourth = data.read();
        data.reset();
        return first == 'P' && second == 'K'
                && ((third == 3 && fourth == 4) || (third == 5 && fourth == 6));
    }

    private static String checkedName(String raw) throws ZipException {
        String path = raw.replace('\\', '/');
        if (path.isBlank() || path.length() > 512 || path.startsWith("/") || path.contains(":")
                || path.contains("!/") || path.chars().anyMatch(c -> Character.isISOControl(c)
                || Character.getType(c) == Character.FORMAT || c == '`' || c == 0x2028 || c == 0x2029)) {
            throw new ZipException("Unsafe archive entry path");
        }
        for (String part : path.split("/")) {
            if (part.isBlank() || part.equals(".") || part.equals("..") || part.endsWith(".") || part.endsWith(" ")) {
                throw new ZipException("Unsafe archive entry path");
            }
        }
        return path;
    }

    private final class MeteredInput extends FilterInputStream {
        private final boolean root;
        private long bytes;

        MeteredInput(InputStream input, boolean root) {
            super(input);
            this.root = root;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Scan cancelled");
            int n = in.read(b, off, len);
            if (n > 0) {
                bytes += n;
                if (root) {
                    if (bytes > limits.maxTotalBytes()) throw new ZipException("Input file size limit exceeded");
                } else {
                    expandedBytes += n;
                    if (bytes > limits.maxEntryBytes()) throw new ZipException("Archive entry size limit exceeded");
                    if (expandedBytes > limits.maxTotalBytes()) throw new ZipException("Total expanded size limit exceeded");
                }
            }
            return n;
        }

        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) == -1 ? -1 : one[0] & 255;
        }

        @Override public void close() {} // The caller owns the archive or parent entry.
    }

    // ZipInputStream alone treats a non-ZIP or a missing central directory as normal EOF.
    // Keep only the possible end record and comment, never the whole directory.
    private static final class ArchiveTail extends FilterInputStream {
        private static final int CAPACITY = 22 + 65535;
        private final byte[] ring = new byte[CAPACITY];
        private int next;
        private long total;

        ArchiveTail(InputStream source) { super(source); }
        @Override public void close() {} // The caller drains and closes the underlying entry.

        @Override public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            if (n > 0) {
                total += n;
                int keep = Math.min(n, CAPACITY);
                int first = Math.min(keep, CAPACITY - next);
                System.arraycopy(b, off + n - keep, ring, next, first);
                System.arraycopy(b, off + n - keep + first, ring, 0, keep - first);
                next = (next + keep) % CAPACITY;
            }
            return n;
        }

        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) == -1 ? -1 : one[0] & 255;
        }

        void checkDirectory(int count) throws ZipException {
            int size = (int) Math.min(total, CAPACITY);
            int start = (next + CAPACITY - size) % CAPACITY;
            ByteBuffer tail = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
            int first = Math.min(size, CAPACITY - start);
            tail.put(ring, start, first).put(ring, 0, size - first);
            for (int i = size - 22; i >= 0; i--) {
                if (tail.getInt(i) != 0x06054b50 || Short.toUnsignedInt(tail.getShort(i + 20)) != size - i - 22) continue;
                if (tail.getInt(i + 4) != 0 || Short.toUnsignedInt(tail.getShort(i + 8)) != count
                        || Short.toUnsignedInt(tail.getShort(i + 10)) != count) continue;
                long length = Integer.toUnsignedLong(tail.getInt(i + 12));
                long offset = Integer.toUnsignedLong(tail.getInt(i + 16));
                if (count == 0 && (length != 0 || offset != 0)) continue;
                if (offset + length == total - size + i && length >= 46L * count) return;
            }
            throw new ZipException("Invalid, truncated or unsupported ZIP directory");
        }
    }
}
