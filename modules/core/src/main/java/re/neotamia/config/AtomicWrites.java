package re.neotamia.config;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.file.FileConfig;
import re.neotamia.nightconfig.core.io.IoUtils;
import re.neotamia.nightconfig.core.io.WritingMode;

/**
 * Builds and saves the file configurations that NTConfig writes itself, so that a crash during a
 * save never leaves a truncated file.
 * <p>
 * They use {@link WritingMode#REPLACE_ATOMIC}: night-config writes the whole file to a sibling
 * temporary file ({@code config.new.tmp.yml} for {@code config.yml}) and renames it over the file.
 * A rename replaces the directory entry, so this class also keeps what the old file carried:
 * symbolic links are followed before the configuration is built, and the temporary file is created
 * beforehand with the POSIX permissions of the file it replaces.
 */
final class AtomicWrites {
    /** Same limit as Linux, so that a cycle of links fails instead of looping. */
    private static final int MAX_SYMBOLIC_LINKS = 40;

    private AtomicWrites() {}

    /**
     * Builds a synchronous file configuration that replaces its file atomically. When {@code path}
     * is a symbolic link, the configuration targets the file at the end of the chain of links: the
     * rename then happens next to that file and the links stay in place.
     *
     * @param path the configuration file
     * @return the file configuration, to save with {@link #save(FileConfig)}
     * @throws NTConfigException if a link cannot be read or the links form a cycle
     */
    static @NotNull FileConfig open(@NotNull Path path) {
        return FileConfig.builder(followLinks(path))
                .sync()
                .writingMode(WritingMode.REPLACE_ATOMIC)
                .build();
    }

    /**
     * Saves a configuration built by {@link #open(Path)}, keeping the permissions of the replaced
     * file. A read-only file is refused, like an in-place write would be: the rename only needs the
     * directory to be writable, so night-config alone would replace it.
     *
     * @param fileConfig the configuration to save
     * @throws NTConfigException if the existing file is read-only or the temporary file cannot be prepared
     */
    static void save(@NotNull FileConfig fileConfig) {
        final Path path = fileConfig.getNioPath();
        final Path temporary = path.resolveSibling(IoUtils.tempConfigFileName(path));
        prepareTemporaryFile(path, temporary);
        try {
            fileConfig.save();
        } catch (RuntimeException e) {
            deleteQuietly(temporary);
            throw e;
        }
    }

    private static @NotNull Path followLinks(@NotNull Path path) {
        Path target = path;
        try {
            for (int links = 0; Files.isSymbolicLink(target); links++) {
                if (links == MAX_SYMBOLIC_LINKS) throw new NTConfigException("Too many levels of symbolic links: " + path);
                // A relative target is relative to the directory of the link.
                target = target.resolveSibling(Files.readSymbolicLink(target));
            }
        } catch (IOException e) {
            throw new NTConfigException("Failed to follow the symbolic link " + path, e);
        }
        return target;
    }

    /**
     * Creates the temporary file that night-config will truncate and fill, with the permissions of
     * the existing file, so that the new content is never more readable than the old one, not even
     * while it is written. Nothing is prepared for a new file or on a file system without POSIX
     * permissions: night-config then creates the temporary file with the default permissions.
     *
     * @param path      the configuration file
     * @param temporary the temporary file night-config writes to
     */
    private static void prepareTemporaryFile(@NotNull Path path, @NotNull Path temporary) {
        if (!Files.exists(path)) return;
        if (!Files.isWritable(path))
            throw new NTConfigException("Cannot write " + path + ": the file is read-only", new AccessDeniedException(path.toString()));
        final Set<PosixFilePermission> permissions = posixPermissions(path);
        if (permissions == null) return;
        try {
            // A leftover of an interrupted save would keep its own permissions.
            Files.deleteIfExists(temporary);
            // Created with the permissions minus the umask, then given the exact permissions.
            Files.createFile(temporary, PosixFilePermissions.asFileAttribute(permissions));
            Files.setPosixFilePermissions(temporary, permissions);
        } catch (IOException e) {
            deleteQuietly(temporary);
            throw new NTConfigException("Failed to prepare the atomic write of " + path, e);
        }
    }

    private static @Nullable Set<PosixFilePermission> posixPermissions(@NotNull Path path) {
        if (!path.getFileSystem().supportedFileAttributeViews().contains("posix")) return null;
        try {
            return Files.getPosixFilePermissions(path);
        } catch (IOException | UnsupportedOperationException e) {
            return null;
        }
    }

    private static void deleteQuietly(@NotNull Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            // The leftover holds the content that failed to be published; it is harmless.
        }
    }
}
