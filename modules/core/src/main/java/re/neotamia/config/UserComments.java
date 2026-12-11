package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Carries the comments of an existing configuration file over to the tree that is about to be
 * written, so that user comments survive a save.
 * <p>
 * Only the keys that both trees contain are handled: a comment attached to a key that the model
 * does not know belongs to an unknown key and stays in the backup. Comments of sections inside a
 * list are carried over by position, and only when the list has the same size in the file and in
 * the rendered tree.
 */
final class UserComments {
    private static final int MAX_HEADER_LINES = 64;

    private UserComments() {}

    /**
     * Copies the header comment and the key comments of {@code source} onto the matching keys of
     * {@code target}. The comments already present on {@code target} (typically the ones generated
     * from the model) are replaced, so the file wins.
     *
     * @param source     the tree read from the existing file
     * @param target     the tree rendered from the model, about to be written
     * @param fileHeader the header read from the raw file, or null if it has none
     */
    static void copy(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target, @Nullable String fileHeader) {
        String header = fileHeader != null ? fileHeader : source.getHeaderComment();
        if (isMeaningful(header)) target.setHeaderComment(header);
        copyKeys(source, target, fileHeader);
    }

    /**
     * Copies the header comment and the comments of the top level keys of {@code source} onto
     * {@code target}, without the file-wins rules. Used to move a rendered tree into the file
     * configuration that writes it; the comments of sub-sections follow their configuration object.
     *
     * @param source the rendered tree
     * @param target the configuration that will be written
     */
    static void copyAll(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target) {
        String header = source.getHeaderComment();
        if (isMeaningful(header)) target.setHeaderComment(header);
        for (UnmodifiableCommentedConfig.Entry entry : source.entrySet()) {
            String comment = entry.getComment();
            if (isMeaningful(comment)) target.setComment(Collections.singletonList(entry.getKey()), comment);
        }
    }

    /**
     * Reads the header comment of a file: the leading block of {@code #} lines when it is separated
     * from the content by a blank line, which is the shape NTConfig writes headers with.
     * <p>
     * The parsers do not expose that block as a header, they attach it, blank line included, to the
     * first key instead.
     *
     * @param path the file to read
     * @return the header text, or null if the file has no such block or cannot be read
     */
    static @Nullable String readFileHeader(@NotNull Path path) {
        try (BufferedReader reader = Files.newBufferedReader(path)) {
            List<String> lines = new ArrayList<>();
            for (int index = 0; index < MAX_HEADER_LINES; index++) {
                String line = reader.readLine();
                if (line == null) return null;
                String trimmed = line.trim();
                if (trimmed.startsWith("#")) {
                    lines.add(stripCommentMark(trimmed));
                    continue;
                }
                if (lines.isEmpty() || !trimmed.isEmpty()) return null;
                String header = String.join("\n", lines);
                return header.isBlank() ? null : header;
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    private static void copyKeys(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target, @Nullable String fileHeader) {
        boolean first = true;
        for (UnmodifiableCommentedConfig.Entry entry : source.entrySet()) {
            String key = entry.getKey();
            List<String> keyPath = Collections.singletonList(key);
            String comment = entry.getComment();
            if (first) {
                first = false;
                // The parser attaches the header block, and the blank line that follows it, to the
                // first key: drop it, the header is written on its own.
                if (fileHeader != null) comment = dropHeader(comment, fileHeader);
            }

            if (!target.contains(keyPath)) continue;
            if (isMeaningful(comment)) target.setComment(keyPath, comment);

            copyValues(entry.getValue(), target.getRaw(keyPath));
        }
    }

    private static void copyValues(@Nullable Object sourceValue, @Nullable Object targetValue) {
        if (sourceValue instanceof UnmodifiableCommentedConfig sourceConfig && targetValue instanceof CommentedConfig targetConfig) {
            copyKeys(sourceConfig, targetConfig, null);
            return;
        }
        if (sourceValue instanceof List<?> sourceList && targetValue instanceof List<?> targetList) {
            // Elements are only matched by position when both lists have the same size: otherwise a
            // removal or an insertion would move the comments onto the wrong element.
            if (sourceList.size() != targetList.size()) return;
            for (int index = 0; index < sourceList.size(); index++) {
                copyValues(sourceList.get(index), targetList.get(index));
            }
        }
    }

    /**
     * Removes the header lines, and the blank lines that follow them, from a key comment.
     *
     * @param comment the comment read for the key, may be null
     * @param header  the header read from the file
     * @return the comment without the header, or null if nothing is left
     */
    private static @Nullable String dropHeader(@Nullable String comment, @NotNull String header) {
        if (comment == null) return null;
        List<String> headerLines = splitLines(header);
        List<String> commentLines = splitLines(comment);
        int index = 0;
        while (index < headerLines.size() && index < commentLines.size()
                && commentLines.get(index).trim().equals(headerLines.get(index).trim())) {
            index++;
        }
        if (index == 0) return comment;
        while (index < commentLines.size() && commentLines.get(index).isBlank()) index++;
        String rest = String.join("\n", commentLines.subList(index, commentLines.size())).trim();
        return rest.isBlank() ? null : rest;
    }

    private static @NotNull List<String> splitLines(@NotNull String text) {
        return new ArrayList<>(List.of(text.split("\n", -1)));
    }

    private static @NotNull String stripCommentMark(@NotNull String line) {
        String comment = line.substring(1);
        if (comment.startsWith(" ")) comment = comment.substring(1);
        return comment;
    }

    private static boolean isMeaningful(@Nullable String comment) {
        return comment != null && !comment.isBlank();
    }
}
