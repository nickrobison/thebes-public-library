package com.nickrobison.tpl.workflow;

import static org.junit.jupiter.api.Assertions.*;

import io.smallrye.mutiny.Uni;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

class PDFBoxExtractorTest {

    private final PDFBoxExtractor extractor = new PDFBoxExtractor();

    private static byte[] pdfWithText(String text) throws Exception {
        try (PDDocument doc = new PDDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(50, 700);
                content.showText(text);
                content.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static RuntimeException awaitFailure(Uni<?> result) {
        try {
            result.await().indefinitely();
        } catch (RuntimeException e) {
            return e;
        }
        throw new AssertionError("Expected extraction to fail");
    }

    @Test
    void extractsTextFromInputStream() throws Exception {
        byte[] pdf = pdfWithText("Thebes extraction test");
        String text =
                extractor.extractText(new ByteArrayInputStream(pdf)).await().indefinitely();
        assertTrue(text.contains("Thebes extraction test"), "unexpected extracted text: " + text);
    }

    @Test
    void extractsTextFromFile() throws Exception {
        Path file = Files.createTempFile("thebes-extractor-test", ".pdf");
        try {
            Files.write(file, pdfWithText("File based extraction"));
            String text = extractor.extractText(file.toFile()).await().indefinitely();
            assertTrue(text.contains("File based extraction"), "unexpected extracted text: " + text);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    void invalidPdfFailsExtraction() {
        RuntimeException failure = awaitFailure(
                extractor.extractText(new ByteArrayInputStream("not a pdf".getBytes(StandardCharsets.UTF_8))));
        assertTrue(failure.getMessage().contains("Failed to extract text"));
    }
}
