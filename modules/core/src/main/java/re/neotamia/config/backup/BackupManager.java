package re.neotamia.config.backup;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.migration.version.MigrationVersion;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HexFormat;

/**
 * Manages backup creation for configuration files.
 * <p>
 * Two kinds of backups exist. The migration backups, made by {@link #createBackup(Path, String)}
 * and its overloads, can be turned off with {@code enabled}. The safety backups, made by
 * {@link #createSafetyBackup(Path, String)} before NTConfig removes the unknown keys of a file or
 * overwrites a file it cannot parse, are always made: a file never loses content without a copy of
 * it, even when backups are disabled.
 *
 * @param backupDirectory the directory where backups are stored
 * @param enabled         whether the migration backups are enabled; the safety backups are made
 *                        either way
 */
public record BackupManager(@NotNull Path backupDirectory, boolean enabled) {
    private static final DateTimeFormatter BACKUP_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final int HASH_BYTES = 4;
    private static final int MAX_BACKUP_ATTEMPTS = 1000;
    private static final String TEMP_FILE_PREFIX = ".backup";
    private static final String TEMP_FILE_SUFFIX = ".tmp";

    /**
     * Creates a backup manager with backups enabled.
     *
     * @param backupDirectory the directory where backups are stored
     */
    public BackupManager(@NotNull Path backupDirectory) {
        this(backupDirectory, true);
    }

    /**
     * Creates a backup of the given configuration file.
     *
     * @param configPath the path to the configuration file to backup
     * @param version    the current version of the configuration (optional, for naming)
     * @return the path to the created backup file, or null if backups are disabled
     * @throws IOException if the backup creation fails
     */
    public @Nullable Path createBackup(@NotNull Path configPath, @Nullable MigrationVersion version) throws IOException {
        return this.createBackup(configPath, version != null ? "v" + version.getVersion() : null);
    }

    /**
     * Creates a backup with a custom suffix.
     * <p>
     * The backup name is {@code <name>_<suffix>_<date>_<hash><extension>}, where the hash is the
     * first 8 hexadecimal characters of the SHA-256 of the content, so two backups of different
     * contents taken in the same second never collide.
     * <p>
     * The content is first written to a temporary file in the backup directory, which gets the
     * permissions of the original file when the file system supports POSIX permissions. That
     * complete file is then published under the backup name with a hard link, which fails when the
     * name is taken: a backup is therefore never overwritten, not even by a concurrent writer, and
     * no empty or truncated file ever appears under a backup name, even if the process is killed.
     * On a file system without hard links the temporary file is moved without replacing an
     * existing file instead. When the file to
     * create already holds the same bytes it is reused as is, and when it holds something else (a
     * hash collision, a corrupted file, a directory) the backup goes to {@code <name>-1},
     * {@code <name>-2}, ... instead. The comparison is made on the full content, not on the hash.
     *
     * @param configPath the path to the configuration file to backup
     * @param suffix     custom suffix for the backup file name
     * @return the path to the created backup file, or null if backups are disabled or the file does
     *         not exist
     * @throws IOException if the backup creation fails
     */
    public @Nullable Path createBackup(@NotNull Path configPath, @Nullable String suffix) throws IOException {
        if (!enabled)
            return null;
        return createSafetyBackup(configPath, suffix);
    }

    /**
     * Creates a backup with a custom suffix, even when backups are disabled.
     * <p>
     * NTConfig calls it before a write removes content from a file: the unknown keys it drops, or a
     * file it cannot parse and overwrites. That backup is the only copy left of the removed content,
     * so {@code enabled} does not apply to it: disabling backups only turns off the migration
     * backups. The name and the way the backup is written are the ones of
     * {@link #createBackup(Path, String)}.
     *
     * @param configPath the path to the configuration file to backup
     * @param suffix     custom suffix for the backup file name
     * @return the path to the created backup file, or null if the file does not exist
     * @throws IOException if the backup creation fails
     */
    public @Nullable Path createSafetyBackup(@NotNull Path configPath, @Nullable String suffix) throws IOException {
        if (!Files.exists(configPath))
            return null;

        byte[] content = Files.readAllBytes(configPath);
        Files.createDirectories(backupDirectory);

        String originalFileName = configPath.getFileName().toString();
        String timestamp = LocalDateTime.now().format(BACKUP_DATE_FORMAT);
        String baseName = getFileNameWithoutExtension(originalFileName);
        String extension = getFileExtension(originalFileName);
        String hash = shortHash(content);

        StringBuilder sb = new StringBuilder(baseName);
        if (suffix != null)
            sb.append("_").append(suffix);
        sb.append("_").append(timestamp);
        sb.append("_").append(hash);
        String backupName = sb.toString();

        // The content is complete in a temporary file before any backup name points to it.
        final Path temporary = Files.createTempFile(backupDirectory, TEMP_FILE_PREFIX, TEMP_FILE_SUFFIX);
        try {
            Files.write(temporary, content);
            copyPermissions(configPath, temporary);

            for (int attempt = 0; attempt < MAX_BACKUP_ATTEMPTS; attempt++) {
                final Path candidate = backupDirectory.resolve(attempt == 0 ? backupName + extension : backupName + "-" + attempt + extension);
                try {
                    publish(temporary, candidate);
                    return candidate;
                } catch (FileAlreadyExistsException e) {
                    if (holdsContent(candidate, content)) return candidate;
                }
            }
            throw new IOException("Could not find a free backup name for " + configPath + " in " + backupDirectory);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * Simple backup with just a timestamp and a content hash.
     *
     * @param configPath the path to the configuration file to backup
     * @return the path to the created backup file, or null if backups are disabled
     * @throws IOException if the backup creation fails
     */
    public Path createBackup(@NotNull Path configPath) throws IOException {
        return createBackup(configPath, (MigrationVersion) null);
    }

    /**
     * Restores a configuration file from a backup.
     *
     * @param backupPath the backup file path
     * @param configPath the original configuration file path
     * @throws IOException if the restore fails
     */
    public void restoreBackup(@NotNull Path backupPath, @NotNull Path configPath) throws IOException {
        Files.copy(backupPath, configPath, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Publishes a complete file under a name, atomically, failing if the name is already taken.
     *
     * @param temporary the complete file
     * @param candidate the backup name
     * @throws FileAlreadyExistsException if the name is taken
     * @throws IOException                if the file cannot be published
     */
    private static void publish(@NotNull Path temporary, @NotNull Path candidate) throws IOException {
        try {
            Files.createLink(candidate, temporary);
        } catch (FileAlreadyExistsException e) {
            throw e;
        } catch (UnsupportedOperationException | FileSystemException e) {
            // No hard links here: a move without REPLACE_EXISTING still refuses a taken name.
            Files.move(temporary, candidate);
        }
    }

    /**
     * Gives the backup the POSIX permissions of the original file, like a copy made with the umask
     * would have, instead of the owner-only permissions of a temporary file. Nothing happens on a
     * file system without POSIX permissions or when they cannot be read or set.
     *
     * @param source the original file
     * @param target the backup being written
     */
    private static void copyPermissions(@NotNull Path source, @NotNull Path target) {
        if (!target.getFileSystem().supportedFileAttributeViews().contains("posix")) return;
        try {
            Files.setPosixFilePermissions(target, Files.getPosixFilePermissions(source));
        } catch (IOException | UnsupportedOperationException e) {
            // The backup keeps the owner-only permissions of the temporary file.
        }
    }

    private @NotNull String getFileNameWithoutExtension(@NotNull String fileName) {
        int lastDot = fileName.lastIndexOf('.');
        return lastDot == -1 ? fileName : fileName.substring(0, lastDot);
    }

    private @NotNull String getFileExtension(@NotNull String fileName) {
        int lastDot = fileName.lastIndexOf('.');
        return lastDot == -1 ? "" : fileName.substring(lastDot);
    }

    private static @NotNull String shortHash(byte[] content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
            return HexFormat.of().formatHex(digest, 0, HASH_BYTES);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * Returns whether an existing file already holds the content of the backup being created, so
     * that a second backup of the same content is not written again.
     *
     * The full content is compared: the hash is already part of the name, so comparing it would
     * hide a hash collision.
     *
     * @param candidate the file found at the backup name
     * @param content   the content to back up
     * @return true if the file holds exactly that content
     */
    private static boolean holdsContent(@NotNull Path candidate, byte[] content) {
        if (!Files.isRegularFile(candidate)) return false;
        try {
            return Arrays.equals(content, Files.readAllBytes(candidate));
        } catch (IOException e) {
            return false;
        }
    }
}
