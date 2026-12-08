package io.github.chamathdilshanc.quizora.ingestion;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Chunks are about 650 tokens (2600 characters, assuming roughly 4 characters per token) with 300 characters of
 * overlap. Cuts prefer paragraph, then sentence, then word boundaries.
 *
 * <p>Module: ingestion (domain).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
class TextChunker {

    static final int TARGET_CHARS = 2600;
    static final int OVERLAP_CHARS = 300;

    List<String> split(String text) {
        var normalized = text.replace("\r\n", "\n")
                .replace('\r', '\n')
                .replaceAll("[\\t\\x0B\\f \\u00A0]+", " ")
                .replaceAll(" ?\n ?", "\n")
                .replaceAll("\n{3,}", "\n\n")
                .strip();
        var chunks = new ArrayList<String>();
        int start = 0;
        while (start < normalized.length()) {
            int end = Math.min(start + TARGET_CHARS, normalized.length());
            if (end < normalized.length()) {
                end = boundary(normalized, start, end);
            }
            var chunk = normalized.substring(start, end).strip();
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
            }
            if (end >= normalized.length()) {
                break;
            }
            start = overlapStart(normalized, start, end);
        }
        return chunks;
    }

    /** Looks for a natural break in the last third of the window. */
    private static int boundary(String text, int start, int end) {
        int earliest = start + TARGET_CHARS * 2 / 3;
        for (var separator : new String[] {"\n\n", ". ", "\n", " "}) {
            int at = text.lastIndexOf(separator, end - separator.length());
            if (at >= earliest) {
                return at + separator.length();
            }
        }
        // No break at all: cut hard, but never between the two halves of a surrogate pair.
        return Character.isHighSurrogate(text.charAt(end - 1)) ? end - 1 : end;
    }

    private static int overlapStart(String text, int previousStart, int end) {
        int from = Math.max(previousStart + 1, end - OVERLAP_CHARS);
        int space = text.indexOf(' ', from);
        if (space >= 0 && space < end) {
            return space + 1;
        }
        return Character.isLowSurrogate(text.charAt(from)) ? from + 1 : from;
    }
}
