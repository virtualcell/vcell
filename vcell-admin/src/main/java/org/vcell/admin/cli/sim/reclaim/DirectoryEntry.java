package org.vcell.admin.cli.sim.reclaim;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.stream.Stream;

/**
 * One entry of a user directory, read with {@code lstat} semantics: a symbolic link is described as a link and is
 * never followed. A directory is measured as a unit with a walk that never follows links.
 *
 * @param bytes    file size; for a directory, the sum of the sizes of everything under it (links counted as links)
 * @param mtimeMs  modification time; for a directory, the newest modification time of anything under it
 * @param entries  number of filesystem objects in the unit (1 for a file or link)
 */
public record DirectoryEntry(String name, Type type, long bytes, long mtimeMs, long entries, String linkTarget) {

    /** The mtime given to a directory unit that changed while it was being measured. */
    public static final long CHANGING_MTIME_MS = Long.MAX_VALUE;

    public enum Type {
        FILE, DIRECTORY, SYMLINK, OTHER;

        public String label() {
            return name().toLowerCase();
        }
    }

    /** Reads one entry without following links. */
    public static DirectoryEntry read(Path path) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        String name = path.getFileName().toString();
        if (attrs.isSymbolicLink()) {
            String target;
            try {
                target = Files.readSymbolicLink(path).toString();
            } catch (IOException e) {
                target = "?(" + e.getMessage() + ")";
            }
            return new DirectoryEntry(name, Type.SYMLINK, attrs.size(), attrs.lastModifiedTime().toMillis(), 1, target);
        }
        if (attrs.isDirectory()) {
            long[] totals = measureTree(path);
            return new DirectoryEntry(name, Type.DIRECTORY, totals[0], totals[1], totals[2], null);
        }
        if (attrs.isRegularFile()) {
            return new DirectoryEntry(name, Type.FILE, attrs.size(), attrs.lastModifiedTime().toMillis(), 1, null);
        }
        return new DirectoryEntry(name, Type.OTHER, attrs.size(), attrs.lastModifiedTime().toMillis(), 1, null);
    }

    /** {bytes, newest mtime, object count} of a tree, never following links (a link is counted, not entered). */
    static long[] measureTree(Path root) throws IOException {
        long[] totals = {0L, Long.MIN_VALUE, 0L};
        // no FOLLOW_LINKS option: links are visited as files and never entered
        Files.walkFileTree(root, EnumSet.noneOf(java.nio.file.FileVisitOption.class), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                totals[1] = Math.max(totals[1], attrs.lastModifiedTime().toMillis());
                totals[2]++;
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                totals[0] += attrs.size();
                totals[1] = Math.max(totals[1], attrs.lastModifiedTime().toMillis());
                totals[2]++;
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                if (exc instanceof NoSuchFileException && !file.equals(root)) {
                    // something inside the unit vanished while it was walked: the unit is changing right now,
                    // so it is dated "newest possible" and the age guard keeps it
                    totals[1] = CHANGING_MTIME_MS;
                    return FileVisitResult.CONTINUE;
                }
                throw exc;
            }
        });
        return totals;
    }

    /**
     * Lists a storage root, one level, without following links and without measuring directories (a user
     * directory is listed later, entry by entry): a directory's bytes are 0 and its mtime is its own.
     */
    public static List<DirectoryEntry> listTop(Path root) throws IOException {
        List<DirectoryEntry> entries = new ArrayList<>();
        for (Path child : sortedChildren(root)) {
            BasicFileAttributes attrs;
            try {
                attrs = Files.readAttributes(child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (NoSuchFileException e) {
                continue;
            }
            if (attrs.isDirectory()) {
                entries.add(new DirectoryEntry(child.getFileName().toString(), Type.DIRECTORY, 0, attrs.lastModifiedTime().toMillis(), 1, null));
            } else {
                entries.add(read(child));
            }
        }
        return entries;
    }

    private static List<Path> sortedChildren(Path dir) throws IOException {
        List<Path> children = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.forEach(children::add);
        }
        children.sort(Comparator.comparing(p -> p.getFileName().toString()));
        return children;
    }

    /** Lists a directory, one level, without following links; sorted by name. */
    public static List<DirectoryEntry> list(Path dir) throws IOException {
        List<Path> children = sortedChildren(dir);
        List<DirectoryEntry> entries = new ArrayList<>(children.size());
        for (Path child : children) {
            try {
                entries.add(read(child));
            } catch (NoSuchFileException e) {
                // vanished between the listing and its lstat (a libzip temp file, a run finishing): nothing to classify
            }
        }
        return entries;
    }
}
