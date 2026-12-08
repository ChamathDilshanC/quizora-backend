package io.github.chamathdilshanc.quizora.ingestion;

import io.github.chamathdilshanc.quizora.common.QuizoraProperties;
import io.github.chamathdilshanc.quizora.document.UploadPolicy;
import io.github.chamathdilshanc.quizora.jobs.PermanentJobException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.tika.exception.TikaException;
import org.apache.tika.exception.WriteLimitReachedException;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.microsoft.ooxml.OOXMLParser;
import org.apache.tika.parser.pdf.PDFParser;
import org.apache.tika.sax.BodyContentHandler;
import org.springframework.stereotype.Component;
import org.xml.sax.SAXException;

/**
 * Uploaded files are hostile input. The parser is chosen from the declared type after checking the file's magic bytes,
 * so a renamed file cannot reach an unexpected parser. Output is capped and parsing is abandoned after a timeout.
 *
 * <p>Module: ingestion (adapter).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
class TextExtractor {

    private final int maxChars;
    private final Duration timeout;

    TextExtractor(QuizoraProperties properties) {
        this.maxChars = properties.limits().maxExtractedChars();
        this.timeout = properties.limits().extractionTimeout();
    }

    /**
     * @throws PermanentJobException if the file does not match its type, cannot be parsed, is too large or contains no
     *     text
     */
    String extract(byte[] content, String contentType) {
        var text = switch (contentType) {
            case UploadPolicy.PDF -> parse(content, "%PDF-", new PDFParser());
            case UploadPolicy.DOCX -> parse(content, "PK\u0003\u0004", new OOXMLParser());
            case UploadPolicy.TEXT, UploadPolicy.MARKDOWN -> plainText(content);
            default -> throw new PermanentJobException("This file type is not supported");
        };
        if (text.isBlank()) {
            throw new PermanentJobException("No text was found. Scanned or image-only documents are not supported.");
        }
        return text;
    }

    private String plainText(byte[] content) {
        var text = new String(content, StandardCharsets.UTF_8);
        if (text.indexOf('\0') >= 0) {
            throw new PermanentJobException("This does not look like a text file");
        }
        if (text.length() > maxChars) {
            throw tooLarge(null);
        }
        return text;
    }

    private String parse(byte[] content, String magic, Parser parser) {
        var header = new String(content, 0, Math.min(content.length, magic.length()), StandardCharsets.ISO_8859_1);
        if (!header.equals(magic)) {
            throw new PermanentJobException("The file content does not match its type");
        }
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            var future = executor.submit(() -> {
                var handler = new BodyContentHandler(maxChars);
                try (var input = new ByteArrayInputStream(content)) {
                    parser.parse(input, handler, new Metadata(), new ParseContext());
                }
                return handler.toString();
            });
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            throw new PermanentJobException("The document took too long to read", ex);
        } catch (ExecutionException ex) {
            var cause = ex.getCause();
            if (WriteLimitReachedException.isWriteLimitReached(cause)) {
                throw tooLarge(cause);
            }
            if (cause instanceof TikaException || cause instanceof SAXException || cause instanceof IOException) {
                throw new PermanentJobException(
                        "The document could not be read. It may be damaged or password-protected.", cause);
            }
            throw new IllegalStateException("Text extraction failed", cause);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Text extraction was interrupted", ex);
        } finally {
            executor.shutdownNow();
        }
    }

    private PermanentJobException tooLarge(Throwable cause) {
        return new PermanentJobException(
                "The document has more than " + maxChars + " characters. Please split it into smaller files.", cause);
    }
}
