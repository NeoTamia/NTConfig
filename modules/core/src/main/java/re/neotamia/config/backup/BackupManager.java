package re.neotamia.config.backup;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.migration.version.MigrationVersion;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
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
 * Manages backup creation for configuration files during migration.
 *
 * @param backupDirectory the directory where backups are stored
 * @param enabled         whether backups are enabled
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
     * The name is reserved by creating the file exclusively, then the content is moved onto it from
     * a complete temporary file: a backup is therefore never overwritten, not even by a concurrent
     * writer, and a failed write never leaves a truncated file under a backup name. When the file to
     * create already holds the same bytes it is reused as is, and when it holds something else (a
     * hash collision, a corrupted file, a directory) the backup goes to {@code <name>-1},
     * {@code <name>-2}, ... instead. The comparison is made on the full content, not on the hash.
     *
     * @param configPath the path to the configuration file to backup
     * @param suffix     custom suffix for the backup file name
     * @return the path to the created backup file, or null if backups are disabled
     * @throws IOException if the backup creation fails
     */
    public @Nullable Path createBackup(@NotNull Path configPath, @Nullable String suffix) throws IOException {
        if (!enabled || !Files.exists(configPath))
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

        // The content is written to a temporary file first, so that a failure in the middle of the
        // write can never leave a truncated file under a backup name.
        Path temporary = Files.createTempFile(backupDirectory, TEMP_FILE_PREFIX, TEMP_FILE_SUFFIX);
        try {
            Files.write(temporary, content);

            for (int attempt = 0; attempt < MAX_BACKUP_ATTEMPTS; attempt++) {
                Path candidate = backupDirectory.resolve(attempt == 0 ? backupName + extension : backupName + "-" + attempt + extension);
                try {
                    Files.createFile(candidate);
                } catch (FileAlreadyExistsException e) {
                    if (holdsContent(candidate, content)) return candidate;
                    continue;
                }

                try {
                    Files.move(temporary, candidate, StandardCopyOption.ATOMIC_MOVE);
                    return candidate;
                } catch (IOException | RuntimeException e) {
                    Files.deleteIfExists(candidate);
                    throw e;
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
