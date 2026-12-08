package io.github.chamathdilshanc.quizora.document;

import io.github.chamathdilshanc.quizora.common.ApiException;
import io.github.chamathdilshanc.quizora.common.QuizoraProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Validates upload metadata and builds object keys inside the caller's own prefix.
 *
 * <p>Module: document (domain).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
public class UploadPolicy {

    public static final String PDF = "application/pdf";
    public static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    public static final String TEXT = "text/plain";
    public static final String MARKDOWN = "text/markdown";

    private static final Map<String, String> EXTENSIONS =
            Map.of(PDF, ".pdf", DOCX, ".docx", TEXT, ".txt", MARKDOWN, ".md");
    private static final Pattern SAFE_SEGMENT = Pattern.compile("[A-Za-z0-9-]{1,64}");

    private final long maxBytes;

    UploadPolicy(QuizoraProperties properties) {
        this.maxBytes = properties.limits().uploadMaxBytes();
    }

    /**
     * @throws ApiException 400 if the type is not allowed, the extension does not match it, or the size is out of range
     */
    void check(String fileName, String contentType, long sizeBytes) {
        var extension = EXTENSIONS.get(contentType);
        if (extension == null) {
            throw ApiException.badRequest("Only PDF, DOCX, TXT and Markdown files are supported");
        }
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(extension)) {
            throw ApiException.badRequest("File name must end with " + extension + " for this file type");
        }
        checkSize(sizeBytes);
    }

    void checkSize(long sizeBytes) {
        if (sizeBytes < 1 || sizeBytes > maxBytes) {
            throw ApiException.badRequest("File must be between 1 byte and " + maxBytes + " bytes");
        }
    }

    boolean isAllowedType(String contentType) {
        return EXTENSIONS.containsKey(contentType);
    }

    /** A new key under {@code users/<user>/}. The original file name is not used, so it cannot influence the path. */
    String newKey(String userId, String contentType) {
        return prefix(userId) + UUID.randomUUID() + EXTENSIONS.get(contentType);
    }

    /** @throws ApiException 400 unless the key is one this policy could have issued to this user */
    void checkOwnKey(String userId, String key) {
        var prefix = prefix(userId);
        if (!key.startsWith(prefix) || !key.substring(prefix.length()).matches("[0-9a-f-]{36}\\.(pdf|docx|txt|md)")) {
            throw ApiException.badRequest("Unknown upload key");
        }
    }

    private static String prefix(String userId) {
        var segment = SAFE_SEGMENT.matcher(userId).matches() ? userId : sha256(userId);
        return "users/" + segment + "/";
    }

    private static String sha256(String value) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
