package com.nickrobison.tpl.workflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nickrobison.tpl.checksum.Blake3Checksum;
import com.nickrobison.tpl.metrics.ImportMetrics;
import com.nickrobison.tpl.model.Artifact;
import com.nickrobison.tpl.model.ArtifactState;
import com.nickrobison.tpl.model.Document;
import com.nickrobison.tpl.search.FTSEntry;
import com.nickrobison.tpl.search.LibraryIndex;
import com.nickrobison.tpl.service.ArtifactPublicationService;
import com.nickrobison.tpl.storage.Storage;
import com.nickrobison.tpl.temp.TempInput;
import com.nickrobison.tpl.validation.PdfValidationResult;
import com.nickrobison.tpl.validation.PdfValidator;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Durable import workflow: PDF validation, artifact storage/checksum, text
 * extraction, and full-text indexing.
 *
 * <p>Each stage checkpoints {@code current_stage} before executing so restarts
 * resume without exposing partial AVAILABLE artifacts. Failed stages retry a
 * bounded number of times, and terminal failures are recorded out-of-band.
 */
@ApplicationScoped
public class ImportWorkflow implements Workflow {

    private static final Logger LOG = Logger.getLogger(ImportWorkflow.class);
    private static final int MAX_RETRIES = 3;
    private static final long RETRY_BACKOFF_MILLIS = 100;
    private static final int MAX_MESSAGE_LENGTH = 1000;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final WorkflowService workflowService;
    private final ArtifactPublicationService publicationService;
    private final ImportMetrics metrics;
    private final TempInput tempInput;
    private final Storage storage;
    private final PdfValidator validator;
    private final Blake3Checksum checksum;
    private final WorkflowFailureRecorder failureRecorder;
    private final PDFExtractor extractor;
    private final LibraryIndex index;
    private final WorkflowEventBus eventBus;

    public ImportWorkflow(WorkflowService workflowService,
                          ArtifactPublicationService publicationService,
                          ImportMetrics metrics,
                          TempInput tempInput,
                          Storage storage,
                          PdfValidator validator,
                          Blake3Checksum checksum,
                          WorkflowFailureRecorder failureRecorder,
                          PDFExtractor extractor,
                          LibraryIndex index,
                          WorkflowEventBus eventBus) {
        this.workflowService = workflowService;
        this.publicationService = publicationService;
        this.metrics = metrics;
        // Injected, not constructed: FilesystemTempInput relies on @PostConstruct to
        // create its temp directory, so `new FilesystemTempInput()` left tempDir null.
        this.tempInput = tempInput;
        this.storage = storage;
        this.validator = validator;
        this.checksum = checksum;
        this.failureRecorder = failureRecorder;
        this.extractor = extractor;
        this.index = index;
        this.eventBus = eventBus;
    }

    @Override
    public Integer getVersion() {
        return 1;
    }

    @Override
    public Uni<WorkflowStatus> getStatus(UUID jobId) {
        if (jobId == null) {
            return Uni.createFrom().nullItem();
        }
        return Uni.createFrom().deferred(() -> {
            WorkflowJob job = workflowService.getStatus(jobId);
            return job == null
                    ? Uni.createFrom().nullItem()
                    : Uni.createFrom().item(job.status);
        }).runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
    }

    @Override
    public Multi<WorkflowStageEvent> getStage(UUID jobId) {
        return eventBus.stream(jobId);
    }

    @Override
    public Uni<String> process(UUID jobId) {
        if (jobId == null) {
            return Uni.createFrom().failure(new WorkflowException("Workflow job id must not be null"));
        }
        return Uni.createFrom().deferred(() -> {
            final WorkflowJob job;
            try {
                job = workflowService.getStatus(jobId);
            } catch (Exception e) {
                return Uni.createFrom().failure(
                        new WorkflowException("Failed to load workflow job " + jobId + ": " + safeMessage(e), e));
            }
            if (job == null) {
                return Uni.createFrom().failure(new WorkflowException("Workflow job not found: " + jobId));
            }
            if (job.status == WorkflowStatus.COMPLETED) {
                return Uni.createFrom().item("");
            }

            final StageState state;
            try {
                state = createState(job);
            } catch (Exception e) {
                recordTerminalFailure(jobId, parseStageOrNull(job.currentStage), null, e);
                return Uni.createFrom().failure(
                        e instanceof WorkflowException ? e : new WorkflowException("Invalid workflow payload: " + safeMessage(e), e));
            }

            final WorkflowStage start = resolveStartStage(job.currentStage);
            state.currentStage = start;
            return loadSourceBytes(state)
                    .chain(() -> runFromStage(state, start))
                    .map(ignored -> state.extractedText == null ? "" : state.extractedText)
                    .onFailure().invoke(failure -> recordTerminalFailure(state, failure));
        }).runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
    }

    private StageState createState(WorkflowJob job) {
        JsonNode payload = parsePayload(job.payload);
        String tempRef = requireText(payload, "tempInputRef");
        String originalFilename = text(payload, "originalFilename");
        if (originalFilename == null || originalFilename.isBlank()) {
            originalFilename = "untitled.pdf";
        }
        UUID requestedDocumentId = null;
        String documentIdText = text(payload, "documentId");
        if (documentIdText != null && !documentIdText.isBlank()) {
            try {
                requestedDocumentId = UUID.fromString(documentIdText);
            } catch (IllegalArgumentException e) {
                throw new WorkflowException("Invalid documentId in workflow payload: " + documentIdText);
            }
        }
        return new StageState(job.id, job.type, tempRef, originalFilename, requestedDocumentId);
    }

    private static JsonNode parsePayload(String payload) {
        try {
            String raw = (payload == null || payload.isBlank()) ? "{}" : payload;
            JsonNode node = OBJECT_MAPPER.readTree(raw);
            if (node == null || !node.isObject()) {
                throw new WorkflowException("Workflow payload must be a JSON object");
            }
            return node;
        } catch (WorkflowException e) {
            throw e;
        } catch (Exception e) {
            throw new WorkflowException("Malformed workflow payload: " + safeMessage(e), e);
        }
    }

    private static String text(JsonNode payload, String field) {
        JsonNode value = payload.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        return value.asText();
    }

    private static String requireText(JsonNode payload, String field) {
        String value = text(payload, field);
        if (value == null || value.isBlank()) {
            throw new WorkflowException("Workflow payload missing required field: " + field);
        }
        return value;
    }

    private Uni<Void> loadSourceBytes(StageState state) {
        return Uni.createFrom().deferred(() -> {
            Throwable tempFailure;
            try (InputStream inputStream = tempInput.load(state.tempRef)) {
                byte[] bytes = inputStream.readAllBytes();
                if (bytes.length == 0) {
                    throw new WorkflowException("Uploaded PDF is empty");
                }
                state.bytes = bytes;
                return Uni.createFrom().voidItem();
            } catch (WorkflowException e) {
                return Uni.createFrom().failure(e);
            } catch (Exception e) {
                tempFailure = e;
            }

            // If the work already reached storage before a failure/restart, temp input
            // may have been cleaned up. Fall back to the durable artifact bytes. This
            // includes STORAGE: the stage checkpoints before publishing, so a crash
            // after commit can resume from STORAGE with the temp file already gone.
            WorkflowStage current = state.currentStage;
            if (current != null
                    && current.ordinal() >= WorkflowStage.STORAGE.ordinal()
                    && current != WorkflowStage.COMPLETED) {
                try {
                    UUID artifactId = workflowService.findArtifactIdByJobProvenance(state.jobId);
                    if (artifactId != null) {
                        try (InputStream stored = storage.load(artifactId)) {
                            byte[] bytes = stored.readAllBytes();
                            if (bytes.length == 0) {
                                return Uni.createFrom().failure(
                                        new WorkflowException("Stored artifact bytes are empty for job " + state.jobId));
                            }
                            state.bytes = bytes;
                            state.artifactId = artifactId;
                            return Uni.createFrom().voidItem();
                        }
                    }
                } catch (WorkflowException e) {
                    return Uni.createFrom().failure(e);
                } catch (Exception fallbackFailure) {
                    LOG.warnf(fallbackFailure, "Failed to fall back to stored artifact bytes for job %s", state.jobId);
                }
            }
            return Uni.createFrom().failure(new WorkflowException(
                    "Failed to load uploaded PDF for tempInputRef " + state.tempRef + ": " + safeMessage(tempFailure),
                    tempFailure));
        });
    }

    private Uni<Void> runFromStage(StageState state, WorkflowStage stage) {
        if (stage == WorkflowStage.COMPLETED) {
            return completeWorkflow(state);
        }
        return Uni.createFrom().deferred(() -> {
            state.currentStage = stage;
            workflowService.markStage(state.jobId, stage);
            publishEvent(state.jobId, stage, WorkflowStatus.RUNNING, "Started " + stage);
            return runStageWithRetry(state.jobId, stage, () -> executeStage(state, stage))
                    .chain(() -> runFromStage(state, nextStage(stage)));
        });
    }

    private Uni<Void> executeStage(StageState state, WorkflowStage stage) {
        return switch (stage) {
            case VALIDATION -> executeValidation(state);
            case STORAGE -> executeStorage(state);
            case VERIFICATION -> Uni.createFrom().voidItem();
            case TEXT_EXTRACTION -> executeTextExtraction(state);
            case INDEXING -> executeIndexing(state);
            default -> Uni.createFrom().failure(new WorkflowException("Unsupported workflow stage: " + stage));
        };
    }

    private Uni<Void> executeValidation(StageState state) {
        return Uni.createFrom().deferred(() -> {
            long sample = metrics.startValidation();
            try {
                if (state.bytes == null || state.bytes.length == 0) {
                    throw new WorkflowException("No uploaded bytes available for validation");
                }
                PdfValidationResult result = validator.validate(new ByteArrayInputStream(state.bytes));
                if (result == null) {
                    throw new WorkflowException("PDF validation returned no result");
                }
                if (!result.isValid()) {
                    String detail = result.getMessage() != null ? result.getMessage() : "Invalid PDF";
                    if (result.getCode() != null && !result.getCode().isBlank()) {
                        detail = detail + " (" + result.getCode() + ")";
                    }
                    throw new WorkflowException("PDF validation failed: " + detail);
                }
                return Uni.createFrom().voidItem();
            } catch (WorkflowException e) {
                return Uni.createFrom().failure(e);
            } catch (Exception e) {
                return Uni.createFrom().failure(new WorkflowException("PDF validation failed: " + safeMessage(e), e));
            } finally {
                metrics.stopValidation(sample);
            }
        });
    }

    private Uni<Void> executeStorage(StageState state) {
        return Uni.createFrom().deferred(() -> {
            long sample = metrics.startStorage();
            try {
                if (state.bytes == null || state.bytes.length == 0) {
                    throw new WorkflowException("No uploaded bytes available for storage");
                }
                String blake3Hash = checksum.calculate(new ByteArrayInputStream(state.bytes));
                QuarkusTransaction.requiringNew().run(() -> persistAndPublishArtifact(state, blake3Hash));
                return Uni.createFrom().voidItem();
            } catch (Exception e) {
                return Uni.createFrom().failure(new WorkflowException("Storage stage failed: " + safeMessage(e), e));
            } finally {
                metrics.stopStorage(sample);
            }
        });
    }

    private void persistAndPublishArtifact(StageState state, String blake3Hash) {
        String physicalMetadataJson = "{\"size\":" + state.bytes.length
                + ",\"mimeType\":\"application/pdf\",\"blake3\":\"" + blake3Hash + "\"}";
        Artifact artifact = WorkflowService.findArtifactByJobProvenance(state.jobId);
        Document target;
        if (artifact != null) {
            // Resume from STORAGE: a prior attempt already committed the rows. Reuse
            // them (and republish/verify under the same artifact id) rather than
            // creating a duplicate Document + Artifact.
            target = Document.findById(artifact.documentId);
            if (target == null) {
                throw new WorkflowException("Document not found for existing artifact " + artifact.id);
            }
            artifact.contentChecksum = blake3Hash;
            artifact.originalFilename = state.originalFilename;
            artifact.physicalMetadataJson = physicalMetadataJson;
        } else {
            if (state.requestedDocumentId != null) {
                target = Document.findById(state.requestedDocumentId);
                if (target == null) {
                    throw new WorkflowException("Document not found: " + state.requestedDocumentId);
                }
            } else {
                Document doc = new Document();
                doc.id = UUID.randomUUID();
                doc.title = state.originalFilename;
                doc.createdAt = Instant.now();
                doc.updatedAt = Instant.now();
                doc.persist();
                target = doc;
            }

            artifact = new Artifact();
            artifact.id = UUID.randomUUID();
            artifact.documentId = target.id;
            artifact.storagePath = "storage:" + artifact.id;
            artifact.contentChecksum = blake3Hash;
            artifact.createdAt = Instant.now();
            artifact.status = ArtifactState.PENDING;
            artifact.originalFilename = state.originalFilename;
            artifact.importProvenanceJson = "{\"mechanism\":\""
                    + (state.jobType == WorkflowType.ADD_ARTIFACT ? "ADD_ARTIFACT" : "WEB_UPLOAD")
                    + "\",\"importOperationId\":\"" + state.jobId + "\"}";
            artifact.physicalMetadataJson = physicalMetadataJson;
            artifact.persist();
        }

        target.updatedAt = Instant.now();
        target.persist();

        try {
            publicationService.publish(artifact, new ByteArrayInputStream(state.bytes), blake3Hash);
        } catch (Exception e) {
            throw new WorkflowException("Artifact publication failed: " + safeMessage(e), e);
        }
        state.documentId = target.id;
        state.artifactId = artifact.id;
    }

    private Uni<Void> executeTextExtraction(StageState state) {
        return Uni.createFrom().deferred(() -> {
            if (state.bytes == null || state.bytes.length == 0) {
                return Uni.createFrom().failure(
                        new WorkflowException("No uploaded bytes available for text extraction"));
            }
            return extractor.extractText(new ByteArrayInputStream(state.bytes))
                    .onItem().transformToUni(text -> {
                        state.extractedText = text == null ? "" : text;
                        return Uni.createFrom().voidItem();
                    });
        });
    }

    private Uni<Void> executeIndexing(StageState state) {
        return Uni.createFrom().deferred(() -> {
            UUID documentId = state.documentId;
            if (documentId == null) {
                documentId = workflowService.findDocumentIdByJobProvenance(state.jobId);
                state.documentId = documentId;
            }
            if (documentId == null) {
                return Uni.createFrom().failure(new WorkflowException(
                        "Cannot index extracted text: no document found for job " + state.jobId));
            }
            FTSEntry entry = new FTSEntry(
                    documentId,
                    Map.of(),
                    state.extractedText == null ? "" : state.extractedText);
            return index.persist(entry);
        });
    }

    private Uni<Void> completeWorkflow(StageState state) {
        return Uni.createFrom().deferred(() -> {
            workflowService.markCompleted(state.jobId);
            state.currentStage = WorkflowStage.COMPLETED;
            publishEvent(state.jobId, WorkflowStage.COMPLETED, WorkflowStatus.COMPLETED, "Workflow completed");
            metrics.completed();
            cleanupTemp(state.tempRef);
            return Uni.createFrom().voidItem();
        });
    }

    private Uni<Void> runStageWithRetry(UUID jobId, WorkflowStage stage, Supplier<Uni<Void>> action) {
        return attemptStage(jobId, stage, action, 1);
    }

    private Uni<Void> attemptStage(UUID jobId, WorkflowStage stage, Supplier<Uni<Void>> action, int attempt) {
        return Uni.createFrom().deferred(() -> action.get())
                .onFailure().recoverWithUni(failure -> {
                    workflowService.incrementRetry(jobId);
                    String message = safeMessage(failure);
                    publishEvent(jobId, stage, WorkflowStatus.RUNNING,
                            "Attempt " + attempt + " failed: " + truncate(message));
                    if (attempt >= MAX_RETRIES) {
                        return Uni.createFrom().failure(new WorkflowException(
                                "Stage " + stage + " failed after " + MAX_RETRIES + " attempts: " + message,
                                failure));
                    }
                    return Uni.createFrom().voidItem()
                            .onItem().delayIt().by(Duration.ofMillis(RETRY_BACKOFF_MILLIS * attempt))
                            .chain(() -> attemptStage(jobId, stage, action, attempt + 1));
                });
    }

    private void recordTerminalFailure(StageState state, Throwable failure) {
        recordTerminalFailure(state.jobId, state.currentStage, state.tempRef, failure);
    }

    private void recordTerminalFailure(UUID jobId, WorkflowStage stage, String tempRef, Throwable failure) {
        String message = truncate(safeMessage(failure));
        WorkflowStage eventStage = stage != null ? stage : WorkflowStage.VALIDATION;

        boolean recorded = false;
        try {
            failureRecorder.recordFailure(jobId, message);
            recorded = true;
        } catch (Throwable recorderFailure) {
            LOG.errorf(recorderFailure, "Failed to record workflow failure for job %s", jobId);
        }
        if (!recorded) {
            try {
                workflowService.markFailed(jobId, message);
            } catch (Throwable fallbackFailure) {
                LOG.errorf(fallbackFailure, "Fallback workflow failure persistence failed for job %s", jobId);
            }
        }

        publishEvent(jobId, eventStage, WorkflowStatus.FAILED, message);
        try {
            metrics.failed();
        } catch (Throwable ignored) {
            // Metrics must never mask the workflow failure.
        }
        cleanupTemp(tempRef);
        LOG.errorf(failure, "Workflow job %s failed during stage %s: %s", jobId, eventStage, message);
    }

    private void publishEvent(UUID jobId, WorkflowStage stage, WorkflowStatus status, String detail) {
        eventBus.publish(new WorkflowStageEvent(
                jobId,
                stage != null ? stage : WorkflowStage.VALIDATION,
                status,
                truncate(detail),
                Instant.now()));
    }

    private void cleanupTemp(String tempRef) {
        if (tempRef == null || tempRef.isBlank()) {
            return;
        }
        try {
            tempInput.cleanup(tempRef);
        } catch (Throwable t) {
            LOG.debugf(t, "Best-effort temp input cleanup failed for ref %s", tempRef);
        }
    }

    static WorkflowStage resolveStartStage(String currentStage) {
        WorkflowStage stage = parseStageOrNull(currentStage);
        if (stage == null || stage == WorkflowStage.COMPLETED) {
            return WorkflowStage.VALIDATION;
        }
        // Re-extract on resume from indexing: extracted text is not persisted in PG,
        // so a restart must reconstruct it before indexing can run.
        if (stage == WorkflowStage.INDEXING) {
            return WorkflowStage.TEXT_EXTRACTION;
        }
        return stage;
    }

    public static WorkflowStage parseStageOrNull(String currentStage) {
        if (currentStage == null || currentStage.isBlank() || currentStage.equalsIgnoreCase("RESTART")) {
            return null;
        }
        try {
            return WorkflowStage.valueOf(currentStage.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static WorkflowStage nextStage(WorkflowStage stage) {
        return switch (stage) {
            case VALIDATION -> WorkflowStage.STORAGE;
            case STORAGE -> WorkflowStage.VERIFICATION;
            case VERIFICATION -> WorkflowStage.TEXT_EXTRACTION;
            case TEXT_EXTRACTION -> WorkflowStage.INDEXING;
            case INDEXING -> WorkflowStage.COMPLETED;
            case COMPLETED -> WorkflowStage.COMPLETED;
        };
    }

    private static String safeMessage(Throwable failure) {
        if (failure == null) {
            return "Unknown workflow failure";
        }
        String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            Throwable cause = failure.getCause();
            if (cause != null && cause.getMessage() != null && !cause.getMessage().isBlank()) {
                message = cause.getMessage();
            }
        }
        return message == null || message.isBlank() ? "Unknown workflow failure" : message;
    }

    private static String truncate(String message) {
        if (message == null) {
            return "Unknown workflow failure";
        }
        return message.length() <= MAX_MESSAGE_LENGTH
                ? message
                : message.substring(0, MAX_MESSAGE_LENGTH);
    }

    private static final class StageState {
        final UUID jobId;
        final WorkflowType jobType;
        final String tempRef;
        final String originalFilename;
        final UUID requestedDocumentId;
        byte[] bytes;
        String extractedText = "";
        UUID documentId;
        UUID artifactId;
        WorkflowStage currentStage;

        StageState(UUID jobId, WorkflowType jobType, String tempRef,
                   String originalFilename, UUID requestedDocumentId) {
            this.jobId = jobId;
            this.jobType = jobType;
            this.tempRef = tempRef;
            this.originalFilename = originalFilename;
            this.requestedDocumentId = requestedDocumentId;
        }
    }

    public static class WorkflowException extends RuntimeException {
        public WorkflowException(String message) {
            super(message);
        }

        public WorkflowException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
