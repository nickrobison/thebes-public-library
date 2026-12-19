package com.nickrobison.tpl.workflow;

import io.smallrye.mutiny.Uni;

import java.io.File;
import java.io.InputStream;

public interface PDFExtractor {

    Uni<String> extractText(File file);

    Uni<String> extractText(InputStream inputStream);
}
