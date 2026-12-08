package io.github.chamathdilshanc.quizora.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.chamathdilshanc.quizora.common.TestProperties;
import io.github.chamathdilshanc.quizora.document.UploadPolicy;
import io.github.chamathdilshanc.quizora.jobs.PermanentJobException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

/**
 * Extraction from real PDF and DOCX bytes, and rejection of hostile input.
 *
 * <p>Module: ingestion (unit test).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class TextExtractorTest {

    private final TextExtractor extractor = new TextExtractor(TestProperties.create());

    @Test
    void readsPdf() throws IOException {
        assertThat(extractor.extract(pdf("Mitochondria produce ATP"), UploadPolicy.PDF))
                .contains("Mitochondria produce ATP");
    }

    @Test
    void readsDocx() throws IOException {
        var out = new ByteArrayOutputStream();
        try (var document = new XWPFDocument()) {
            document.createParagraph().createRun().setText("Photosynthesis happens in chloroplasts");
            document.write(out);
        }

        assertThat(extractor.extract(out.toByteArray(), UploadPolicy.DOCX))
                .contains("Photosynthesis happens in chloroplasts");
    }

    @Test
    void readsPlainText() {
        assertThat(extractor.extract(bytes("# Notes"), UploadPolicy.MARKDOWN)).isEqualTo("# Notes");
    }

    @Test
    void rejectsContentThatDoesNotMatchItsType() {
        assertThatThrownBy(() -> extractor.extract(bytes("<html></html>"), UploadPolicy.PDF))
                .isInstanceOf(PermanentJobException.class)
                .hasMessageContaining("does not match");
    }

    @Test
    void rejectsDamagedPdf() {
        assertThatThrownBy(() -> extractor.extract(bytes("%PDF-1.7 garbage"), UploadPolicy.PDF))
                .isInstanceOf(PermanentJobException.class);
    }

    @Test
    void rejectsBinaryDisguisedAsText() {
        assertThatThrownBy(() -> extractor.extract(new byte[] {'a', 0, 'b'}, UploadPolicy.TEXT))
                .isInstanceOf(PermanentJobException.class);
    }

    @Test
    void rejectsDocumentsWithoutText() throws IOException {
        var emptyPdf = pdf(null);

        assertThatThrownBy(() -> extractor.extract(emptyPdf, UploadPolicy.PDF))
                .isInstanceOf(PermanentJobException.class)
                .hasMessageContaining("No text");
    }

    @Test
    void enforcesTheCharacterLimit() throws IOException {
        var small = new TextExtractor(TestProperties.create(1000));
        var longPdf = pdf("word ".repeat(400));

        assertThatThrownBy(() -> small.extract(longPdf, UploadPolicy.PDF))
                .isInstanceOf(PermanentJobException.class)
                .hasMessageContaining("more than 1000");
        assertThatThrownBy(() -> small.extract(bytes("x".repeat(1001)), UploadPolicy.TEXT))
                .isInstanceOf(PermanentJobException.class)
                .hasMessageContaining("more than 1000");
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] pdf(String line) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var document = new PDDocument()) {
            var page = new PDPage();
            document.addPage(page);
            if (line != null) {
                try (var content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    content.newLineAtOffset(50, 700);
                    content.showText(line);
                    content.endText();
                }
            }
            document.save(out);
        }
        return out.toByteArray();
    }
}
