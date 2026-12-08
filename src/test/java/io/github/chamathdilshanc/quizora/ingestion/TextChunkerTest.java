package io.github.chamathdilshanc.quizora.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Chunking boundaries, overlap and coverage.
 *
 * <p>Module: ingestion (unit test).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class TextChunkerTest {

    private final TextChunker chunker = new TextChunker();

    @Test
    void shortTextBecomesOneNormalizedChunk() {
        assertThat(chunker.split("  Hello\t\t world\r\n\r\n\r\n\r\nBye  ")).containsExactly("Hello world\n\nBye");
    }

    @Test
    void blankTextProducesNoChunks() {
        assertThat(chunker.split(" \n\t ")).isEmpty();
    }

    @Test
    void longTextIsSplitWithoutLosingSentences() {
        var sentences = IntStream.range(0, 400)
                .mapToObj(i -> "Sentence number " + i + " explains one fact.")
                .toList();

        var chunks = chunker.split(String.join(" ", sentences));

        assertThat(chunks)
                .hasSizeGreaterThan(3)
                .allSatisfy(chunk -> assertThat(chunk.length()).isLessThanOrEqualTo(TextChunker.TARGET_CHARS));
        var joined = String.join("\n", chunks);
        assertThat(sentences).allSatisfy(sentence -> assertThat(joined).contains(sentence));
    }

    @Test
    void neighbouringChunksOverlap() {
        var text = IntStream.range(0, 1500).mapToObj(i -> "word" + i).collect(Collectors.joining(" "));

        var chunks = chunker.split(text);

        var secondStart = chunks.get(1).substring(0, 20);
        assertThat(chunks.getFirst()).contains(secondStart);
    }

    @Test
    void textWithoutSpacesStillTerminatesAndKeepsSurrogatePairsWhole() {
        var text = "a" + "😀".repeat(4000);

        var chunks = chunker.split(text);

        assertThat(chunks).hasSizeGreaterThan(1).allSatisfy(chunk -> {
            assertThat(Character.isLowSurrogate(chunk.charAt(0))).isFalse();
            assertThat(Character.isHighSurrogate(chunk.charAt(chunk.length() - 1)))
                    .isFalse();
        });
    }
}
