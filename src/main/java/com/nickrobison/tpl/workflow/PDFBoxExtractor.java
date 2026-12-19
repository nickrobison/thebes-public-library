package com.nickrobison.tpl.workflow;

import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Uni;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.NonSeekableRandomAccessReadInputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.*;

public class PDFBoxExtractor implements PDFExtractor {

    @Override
    @Blocking
    public Uni<String> extractText(File file) {
        return Uni.createFrom().deferred(() -> {
            try (FileInputStream fileInputStream = new FileInputStream(file)) {
                return extractText(fileInputStream);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private String extractTextImpl(InputStream inputStream) {
        try (PDDocument pdDocument = Loader.loadPDF(new NonSeekableRandomAccessReadInputStream(inputStream))) {
            final PDFTextStripper pdfTextStripper = new PDFTextStripper();
            pdfTextStripper.setStartPage(0);
            pdfTextStripper.setEndPage(pdDocument.getNumberOfPages());
            return pdfTextStripper.getText(pdDocument);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public Uni<String> extractText(InputStream inputStream) {
        return Uni.createFrom().item(() -> extractTextImpl(inputStream));
    }
}
