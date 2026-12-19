package com.nickrobison.tpl.workflow;

import com.nickrobison.tpl.search.FTSEntry;
import com.nickrobison.tpl.search.LibraryIndex;
import com.nickrobison.tpl.storage.Storage;
import com.nickrobison.tpl.validation.PdfValidationResult;
import com.nickrobison.tpl.validation.PdfValidator;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor;
import org.jboss.logging.Logger;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.UUID;

/**
 * We assume the document has been persisted to storage
 */
public class V1ImportWorkflow implements Workflow {

    private static final Logger logger = Logger.getLogger(V1ImportWorkflow.class);

    private final PdfValidator validator;
    private final PDFExtractor extractor;
    private final LibraryIndex index;
    private final Storage storage;
    private final BroadcastProcessor<String> publisher;

    public V1ImportWorkflow(PdfValidator validator, PDFExtractor extractor, LibraryIndex index, Storage storage) {
        this.validator = validator;
        this.extractor = extractor;
        this.index = index;
        this.storage = storage;
        this.publisher = BroadcastProcessor.create();
    }

    @Override
    public Integer getVersion() {
        return 1;
    }

    @Override
    public Uni<String> getStatus() {
        return Uni.createFrom().item("Ok, I think?");
    }

    @Override
    public Multi<String> getStage() {
        return Multi.createFrom().publisher(this.publisher);
    }

    @Override
    public Uni<String> process(UUID documentId) {
        return Uni.createFrom().deferred(() -> {
            try (InputStream inputStream = this.storage.load(documentId)) {
                // Buffer the bytes so each stage reads from its own fresh stream,
                // and so the stream is not closed before the async pipeline runs.
                byte[] bytes = inputStream.readAllBytes();
                return handleValidation(new ByteArrayInputStream(bytes))
                        .onItem().transformToUni(unused ->
                                handleTextExtraction(new ByteArrayInputStream(bytes)))
                        .onItem().transformToUni(text ->
                                handleIndexing(documentId, text).replaceWith(text));
            } catch (IOException e) {
                return Uni.createFrom().failure(e);
            }
        });
    }

    private Uni<Void> handleValidation(InputStream inputStream) {
        return Uni.createFrom().item(() -> this.validator.validate(inputStream))
                .onItem()
                .transformToUni(result -> {
                    if (!result.isValid()) {
                        return Uni.createFrom().failure(new RuntimeException("PDF validation failed"));
                    } else {
                        return Uni.createFrom().voidItem();
                    }
                });
    }

    private Uni<String> handleTextExtraction(InputStream inputStream) {
        // TODO: Blocking, so we need to be careful
        return this.extractor.extractText(inputStream);
    }

    private Uni<Void> handleIndexing(UUID id, String content) {
        return Uni.createFrom().deferred(() -> {
            final FTSEntry ftsEntry = new FTSEntry(id, Map.of(), content);
            return this.index.persist(ftsEntry);
        });
    }


}
