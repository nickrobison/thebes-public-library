package com.nickrobison.tpl.workflow;

import io.opentelemetry.instrumentation.annotations.WithSpan;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

@ApplicationScoped
public class PDFBoxExtractor implements PDFExtractor {

    @WithSpan("import.text_extraction")
    @Override
    public Uni<String> extractText(File file) {
        return Uni.createFrom()
                .item(() -> {
                    try (PDDocument document = Loader.loadPDF(file)) {
                        return stripText(document);
                    } catch (Exception e) {
                        throw new RuntimeException("Failed to extract text from file " + file, e);
                    }
                })
                .runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
    }

    @WithSpan("import.text_extraction")
    @Override
    public Uni<String> extractText(InputStream inputStream) {
        return Uni.createFrom()
                .item(() -> {
                    try {
                        byte[] bytes = inputStream.readAllBytes();
                        try (PDDocument document = Loader.loadPDF(bytes)) {
                            return stripText(document);
                        }
                    } catch (Exception e) {
                        throw new RuntimeException("Failed to extract text from PDF stream", e);
                    }
                })
                .runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
    }

    private static String stripText(PDDocument document) throws IOException {
        return new PDFTextStripper().getText(document);
    }
}
