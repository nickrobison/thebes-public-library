package com.nickrobison.tpl.workflow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.nickrobison.tpl.checksum.Blake3Checksum;
import com.nickrobison.tpl.metrics.ImportMetrics;
import com.nickrobison.tpl.search.FTSEntry;
import com.nickrobison.tpl.search.LibraryIndex;
import com.nickrobison.tpl.service.ArtifactImportService;
import com.nickrobison.tpl.storage.Storage;
import com.nickrobison.tpl.temp.TempInput;
import com.nickrobison.tpl.validation.PdfValidationResult;
import com.nickrobison.tpl.validation.PdfValidator;
import io.quarkus.test.InjectMock;
import io.quarkus.test.component.QuarkusComponentTest;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@QuarkusComponentTest
class ImportWorkflowComponentTest {

    private static final ObjectMapper TEST_MAPPER =
            JsonMapper.builder().findAndAddModules().build();

    @Inject
    ImportWorkflow workflow;

    @InjectMock
    WorkflowService workflowService;

    @InjectMock
    ArtifactImportService artifactImportService;

    @InjectMock
    ImportMetrics metrics;

    @InjectMock
    TempInput tempInput;

    @InjectMock
    Storage storage;

    @InjectMock
    PdfValidator validator;

    @InjectMock
    Blake3Checksum checksum;

    @InjectMock
    WorkflowFailureRecorder failureRecorder;

    @InjectMock
    PDFExtractor extractor;

    @InjectMock
    LibraryIndex index;

    @InjectMock
    WorkflowEventBus eventBus;

    @ApplicationScoped
    public static class TestObjectMapperProducer {
        @Produces
        @Singleton
        ObjectMapper objectMapper() {
            return JsonMapper.builder().findAndAddModules().build();
        }
    }

    private static final String TEMP_REF = "temp-ref";
    private static final String FILENAME = "book.pdf";
    private static final byte[] PDF_BYTES = "%PDF-1.4 test %%EOF".getBytes(StandardCharsets.UTF_8);

    private WorkflowJob job(WorkflowStage stage) throws Exception {
        WorkflowJob job = new WorkflowJob();
        job.id = UUID.randomUUID();
        job.type = WorkflowType.IMPORT_SINGLE;
        job.status = WorkflowStatus.RUNNING;
        job.currentStage = stage == null ? null : stage.name();
        job.payload = TEST_MAPPER.writeValueAsString(WorkflowPayload.upload(TEMP_REF, FILENAME));
        when(workflowService.getStatus(job.id)).thenReturn(job);
        return job;
    }

    private void stubSuccessfulStages(UUID jobId, UUID documentId, UUID artifactId) throws Exception {
        when(tempInput.load(TEMP_REF)).thenReturn(new ByteArrayInputStream(PDF_BYTES));
        when(validator.validate(any(InputStream.class)))
                .thenReturn(new PdfValidationResult(true, "VALID", "PDF structurally valid", null));
        when(checksum.calculate(any(InputStream.class))).thenReturn("blake3");
        when(artifactImportService.registerAndPublish(
                        eq(jobId),
                        eq(WorkflowType.IMPORT_SINGLE),
                        isNull(),
                        eq(FILENAME),
                        any(byte[].class),
                        eq("blake3")))
                .thenReturn(new ArtifactImportService.Registration(documentId, artifactId));
        when(extractor.extractText(any(InputStream.class)))
                .thenReturn(Uni.createFrom().item("extracted text"));
        when(index.persist(any(FTSEntry.class))).thenReturn(Uni.createFrom().voidItem());
    }

    private List<WorkflowStageEvent> publishedEvents() {
        ArgumentCaptor<WorkflowStageEvent> captor = ArgumentCaptor.forClass(WorkflowStageEvent.class);
        verify(eventBus, atLeastOnce()).publish(captor.capture());
        return captor.getAllValues();
    }

    private static RuntimeException awaitFailure(Uni<String> result) {
        try {
            result.await().indefinitely();
        } catch (RuntimeException e) {
            return e;
        }
        throw new AssertionError("Expected workflow to fail");
    }

    @Test
    void happyPathRunsAllStagesPublishesEventsAndCleansUp() throws Exception {
        UUID documentId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        WorkflowJob job = job(null);
        stubSuccessfulStages(job.id, documentId, artifactId);

        String result = workflow.process(job.id).await().indefinitely();

        assertEquals("extracted text", result);
        verify(validator).validate(any(InputStream.class));
        verify(checksum).calculate(any(InputStream.class));
        verify(artifactImportService)
                .registerAndPublish(
                        eq(job.id),
                        eq(WorkflowType.IMPORT_SINGLE),
                        isNull(),
                        eq(FILENAME),
                        any(byte[].class),
                        eq("blake3"));
        ArgumentCaptor<FTSEntry> entryCaptor = ArgumentCaptor.forClass(FTSEntry.class);
        verify(index).persist(entryCaptor.capture());
        assertEquals(documentId, entryCaptor.getValue().id());
        assertEquals("extracted text", entryCaptor.getValue().content());
        verify(workflowService).markCompleted(job.id);
        verify(tempInput).cleanup(TEMP_REF);
        verify(metrics).completed();
        verify(failureRecorder, never()).recordFailure(any(), any());

        List<WorkflowStageEvent> events = publishedEvents();
        assertEquals(
                List.of(
                        WorkflowStage.VALIDATION,
                        WorkflowStage.STORAGE,
                        WorkflowStage.VERIFICATION,
                        WorkflowStage.TEXT_EXTRACTION,
                        WorkflowStage.INDEXING,
                        WorkflowStage.COMPLETED),
                events.stream().map(WorkflowStageEvent::stage).toList());
        assertEquals(
                List.of(
                        WorkflowStatus.RUNNING,
                        WorkflowStatus.RUNNING,
                        WorkflowStatus.RUNNING,
                        WorkflowStatus.RUNNING,
                        WorkflowStatus.RUNNING,
                        WorkflowStatus.COMPLETED),
                events.stream().map(WorkflowStageEvent::status).toList());
    }

    @Test
    void validationFailureRetriesRecordsFailureAndCleansUp() throws Exception {
        WorkflowJob job = job(null);
        when(tempInput.load(TEMP_REF)).thenReturn(new ByteArrayInputStream(PDF_BYTES));
        when(validator.validate(any(InputStream.class)))
                .thenReturn(new PdfValidationResult(false, "INVALID_HEADER", "Not a valid PDF file", null));

        RuntimeException failure = awaitFailure(workflow.process(job.id));

        assertTrue(failure.getMessage().contains("PDF validation failed"), failure.getMessage());
        verify(validator, times(3)).validate(any(InputStream.class));
        verify(workflowService, times(3)).incrementRetry(job.id);
        verify(failureRecorder).recordFailure(eq(job.id), contains("PDF validation failed"));
        verify(tempInput).cleanup(TEMP_REF);
        verify(metrics).failed();
        verify(metrics, never()).completed();
        verifyNoInteractions(artifactImportService);

        List<WorkflowStageEvent> events = publishedEvents();
        WorkflowStageEvent last = events.get(events.size() - 1);
        assertEquals(WorkflowStatus.FAILED, last.status());
        assertEquals(WorkflowStage.VALIDATION, last.stage());
    }

    @Test
    void malformedPayloadFailsWithoutTouchingTempOrStages() throws Exception {
        WorkflowJob job = job(null);
        job.payload = "not-json";

        RuntimeException failure = awaitFailure(workflow.process(job.id));

        assertTrue(failure.getMessage().contains("Malformed workflow payload"), failure.getMessage());
        verify(failureRecorder).recordFailure(eq(job.id), contains("Malformed workflow payload"));
        verifyNoInteractions(tempInput, validator, artifactImportService);
        // getStatus was used to load the job, but no stage was checkpointed.
        verify(workflowService, never()).markStage(any(), any());
    }

    @Test
    void resumeFromStorageFallsBackToStoredBytes() throws Exception {
        UUID documentId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        WorkflowJob job = job(WorkflowStage.STORAGE);
        when(tempInput.load(TEMP_REF)).thenThrow(new RuntimeException("temp input was cleaned up"));
        when(workflowService.findArtifactIdByJobProvenance(job.id)).thenReturn(artifactId);
        when(storage.load(artifactId)).thenReturn(new ByteArrayInputStream(PDF_BYTES));
        when(validator.validate(any(InputStream.class)))
                .thenReturn(new PdfValidationResult(true, "VALID", "PDF structurally valid", null));
        when(checksum.calculate(any(InputStream.class))).thenReturn("blake3");
        when(artifactImportService.registerAndPublish(
                        eq(job.id),
                        eq(WorkflowType.IMPORT_SINGLE),
                        isNull(),
                        eq(FILENAME),
                        any(byte[].class),
                        eq("blake3")))
                .thenReturn(new ArtifactImportService.Registration(documentId, artifactId));
        when(extractor.extractText(any(InputStream.class)))
                .thenReturn(Uni.createFrom().item("resumed text"));
        when(index.persist(any(FTSEntry.class))).thenReturn(Uni.createFrom().voidItem());

        String result = workflow.process(job.id).await().indefinitely();

        assertEquals("resumed text", result);
        verify(storage).load(artifactId);
        verify(artifactImportService)
                .registerAndPublish(
                        eq(job.id),
                        eq(WorkflowType.IMPORT_SINGLE),
                        isNull(),
                        eq(FILENAME),
                        any(byte[].class),
                        eq("blake3"));
        verify(workflowService).markCompleted(job.id);
        verify(tempInput).cleanup(TEMP_REF);
    }
}
