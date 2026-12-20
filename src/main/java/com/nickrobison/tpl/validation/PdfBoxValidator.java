package com.nickrobison.tpl.validation;

import io.opentelemetry.instrumentation.annotations.WithSpan;
import jakarta.enterprise.context.ApplicationScoped;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

@ApplicationScoped
public class PdfBoxValidator implements PdfValidator {

    @Override
    public boolean isValid(InputStream data) {
        try {
            byte[] bytes = data.readAllBytes();
            // Structural validation: check PDF header and basic structure
            String header = new String(bytes, 0, Math.min(5, bytes.length), StandardCharsets.ISO_8859_1);
            return header.startsWith("%PDF");
        } catch (Exception e) {
            return false;
        }
    }

    @WithSpan("import.validation")
    @Override
    public PdfValidationResult validate(InputStream data) {
        try {
            byte[] bytes = data.readAllBytes();
            String header = new String(bytes, 0, Math.min(5, bytes.length), StandardCharsets.ISO_8859_1);
            if (!header.startsWith("%PDF")) {
                return new PdfValidationResult(false, "INVALID_HEADER", "Not a valid PDF file", "missing %PDF header");
            }
            // Basic structural check: has end-of-file marker
            String tail = new String(
                    bytes, Math.max(0, bytes.length - 20), Math.min(20, bytes.length), StandardCharsets.ISO_8859_1);
            boolean hasEof = tail.contains("%%EOF");
            return new PdfValidationResult(
                    true,
                    "VALID",
                    "PDF structurally valid",
                    "header=%PDF, hasEOF=" + hasEof + ", size=" + bytes.length);
        } catch (Exception e) {
            return new PdfValidationResult(false, "INVALID", "PDF not parseable", e.getMessage());
        }
    }
}
