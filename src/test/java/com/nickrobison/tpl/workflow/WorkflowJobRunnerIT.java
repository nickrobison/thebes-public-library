package com.nickrobison.tpl.workflow;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

import com.nickrobison.tpl.model.Artifact;
import com.nickrobison.tpl.model.ArtifactState;
import com.nickrobison.tpl.model.Artifact_;
import com.nickrobison.tpl.model.Document;
import com.nickrobison.tpl.model.Document_;
import com.nickrobison.tpl.search.LibraryIndex;
import com.nickrobison.tpl.storage.Storage;
import com.nickrobison.tpl.temp.TempInput;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Integration tests for the durable workflow job runner.
 *
 * Regression coverage for the stage-advance bug that let jobs complete without
 * persisting any document: the happy path asserts that a COMPLETED job leaves
 * a Document with an AVAILABLE Artifact behind.
 *
 * Jobs are committed with {@code QuarkusTransaction.requiringNew()} as
 * {@code UploadResource} does in production so the runner and its out-of-band
 * failure recording can observe them.
 */
@QuarkusTest
public class WorkflowJobRunnerIT {

    @Inject
    WorkflowJobRunner runner;

    @Inject
    TempInput tempInput;

    @Inject
    LibraryIndex libraryIndex;

    @Inject
    Storage storage;

    private static byte[] generatePdf() throws Exception {
        return generatePdf(null);
    }

    private static byte[] generatePdf(String text) throws Exception {
        try (PDDocument doc = new PDDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            if (text != null) {
                try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    content.newLineAtOffset(50, 700);
                    content.showText(text);
                    content.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static WorkflowJob newJob(String payload) {
        WorkflowJob job = new WorkflowJob();
        job.id = UUID.randomUUID();
        job.type = WorkflowType.IMPORT_SINGLE;
        job.status = WorkflowStatus.PENDING;
        job.payload = payload;
        job.submittedAt = Instant.now();
        QuarkusTransaction.requiringNew().run(job::persist);
        return job;
    }

    private static WorkflowJob loadJob(UUID id) {
        try {
            return QuarkusTransaction.requiringNew()
                    .call(() -> WorkflowJob_.repo().findById(id));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static WorkflowJob waitFor(UUID id, WorkflowStatus status, Duration timeout) {
        await().atMost(timeout).pollInterval(Duration.ofMillis(200)).until(() -> {
            WorkflowJob job = loadJob(id);
            return job != null && job.status == status;
        });
        return loadJob(id);
    }

    private void waitForSearch(UUID documentId, String query) {
        await().atMost(Duration.ofSeconds(20))
                .pollInterval(Duration.ofMillis(300))
                .ignoreExceptions()
                .until(() -> {
                    List<UUID> ids = libraryIndex
                            .search(query)
                            .collect()
                            .asList()
                            .await()
                            .indefinitely();
                    return ids.contains(documentId);
                });
    }

    @Test
    public void claimRejectsNonPending() {
        WorkflowJob job = newJob("{}");
        assertTrue(runner.claim(job.id));
        assertEquals(WorkflowStatus.RUNNING, WorkflowJob_.repo().findById(job.id).status);

        // Second claim loses the race.
        assertFalse(runner.claim(job.id));
    }

    @Test
    public void runCompletesImportAndPersistsArtifact() throws Exception {
        byte[] pdf = generatePdf();
        String ref = tempInput.store(new ByteArrayInputStream(pdf));
        WorkflowJob job = newJob("{\"tempInputRef\":\"" + ref + "\",\"originalFilename\":\"sample.pdf\"}");

        assertTrue(runner.claim(job.id));
        runner.run(job.id);

        WorkflowJob done = waitFor(job.id, WorkflowStatus.COMPLETED, Duration.ofSeconds(30));
        assertNotNull(done, "job should reach COMPLETED");
        assertEquals(WorkflowStatus.COMPLETED, done.status);
        assertEquals(WorkflowStage.COMPLETED.name(), done.currentStage);
        assertEquals(0, done.retryCount);
        assertNotNull(done.completedAt);

        // Regression: COMPLETED must not fire with a document/artifact silently missing.
        Artifact artifact = Artifact_.repo()
                .find("importProvenanceJson LIKE ?1", "%\"" + job.id + "\"%")
                .firstResult();
        assertNotNull(artifact, "COMPLETED job must persist an artifact with this job's provenance");
        assertEquals(ArtifactState.AVAILABLE, artifact.status);
        Document doc = Document_.repo().findById(artifact.documentId);
        assertNotNull(doc);
        assertEquals("sample.pdf", doc.title);
        // Temp input cleanup contract: successful imports remove staged bytes.
        assertThrows(RuntimeException.class, () -> tempInput.load(ref));
    }

    @Test
    public void runExtractsTextAndIndexesElasticsearch() throws Exception {
        String token = "thebesindexed" + UUID.randomUUID().toString().replace("-", "");
        byte[] pdf = generatePdf(token);
        String ref = tempInput.store(new ByteArrayInputStream(pdf));
        WorkflowJob job = newJob("{\"tempInputRef\":\"" + ref + "\",\"originalFilename\":\"indexed.pdf\"}");

        assertTrue(runner.claim(job.id));
        runner.run(job.id);

        WorkflowJob done = waitFor(job.id, WorkflowStatus.COMPLETED, Duration.ofSeconds(30));
        assertNotNull(done);
        assertEquals(WorkflowStatus.COMPLETED, done.status);

        Artifact artifact = Artifact_.repo()
                .find("importProvenanceJson LIKE ?1", "%\"" + job.id + "\"%")
                .firstResult();
        assertNotNull(artifact);
        waitForSearch(artifact.documentId, token);
    }

    @Test
    public void invalidPdfFailsWithTerminalStatusAndNoArtifact() throws Exception {
        String ref = tempInput.store(new ByteArrayInputStream("not a pdf".getBytes(StandardCharsets.UTF_8)));
        WorkflowJob job = newJob("{\"tempInputRef\":\"" + ref + "\",\"originalFilename\":\"broken.pdf\"}");

        assertTrue(runner.claim(job.id));
        runner.run(job.id);

        WorkflowJob failed = waitFor(job.id, WorkflowStatus.FAILED, Duration.ofSeconds(30));
        assertNotNull(failed);
        assertEquals(WorkflowStatus.FAILED, failed.status);
        assertEquals(3, failed.retryCount);
        assertNotNull(failed.failureReason);
        assertTrue(
                failed.failureReason.contains("PDF validation failed") || failed.failureReason.contains("VALIDATION"),
                failed.failureReason);

        long artifacts = Artifact_.repo().count("importProvenanceJson LIKE ?1", "%\"" + job.id + "\"%");
        assertEquals(0, artifacts, "validation failure must not expose a partial artifact");
        // Temp input cleanup contract: terminal failures remove staged bytes.
        assertThrows(RuntimeException.class, () -> tempInput.load(ref));
    }

    @Test
    public void missingRequiredPayloadFieldFailsWithClearReason() {
        WorkflowJob job = newJob("{\"originalFilename\":\"missing-ref.pdf\"}");

        assertTrue(runner.claim(job.id));
        runner.run(job.id);

        WorkflowJob failed = waitFor(job.id, WorkflowStatus.FAILED, Duration.ofSeconds(10));
        assertNotNull(failed);
        assertEquals(WorkflowStatus.FAILED, failed.status);
        assertNotNull(failed.failureReason);
        assertTrue(failed.failureReason.contains("tempInputRef"), failed.failureReason);
        assertEquals(0, Artifact_.repo().count("importProvenanceJson LIKE ?1", "%\"" + job.id + "\"%"));
    }

    @Test
    public void malformedJsonPayloadFailsWithClearReason() {
        WorkflowJob job = newJob("not-json");

        assertTrue(runner.claim(job.id));
        runner.run(job.id);

        WorkflowJob failed = waitFor(job.id, WorkflowStatus.FAILED, Duration.ofSeconds(10));
        assertNotNull(failed);
        assertEquals(WorkflowStatus.FAILED, failed.status);
        assertNotNull(failed.failureReason);
        assertTrue(failed.failureReason.contains("Malformed workflow payload"), failed.failureReason);
    }

    @Test
    public void runResumesFromPersistedStage() throws Exception {
        String token = "thebesresumed" + UUID.randomUUID().toString().replace("-", "");
        byte[] pdf = generatePdf(token);
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();

        QuarkusTransaction.requiringNew().run(() -> {
            Document doc = new Document();
            doc.id = documentId;
            doc.title = "resumed.pdf";
            doc.createdAt = Instant.now();
            doc.updatedAt = Instant.now();
            doc.persist();

            Artifact artifact = new Artifact();
            artifact.id = artifactId;
            artifact.documentId = documentId;
            artifact.storagePath = "storage:" + artifact.id;
            artifact.contentChecksum = "existing";
            artifact.createdAt = Instant.now();
            artifact.status = ArtifactState.AVAILABLE;
            artifact.originalFilename = "resumed.pdf";
            artifact.importProvenanceJson = "{\"mechanism\":\"WEB_UPLOAD\",\"importOperationId\":\"" + jobId + "\"}";
            artifact.persist();
        });
        // Temp input is gone (cleaned after a prior terminal failure); resume must
        // fall back to the durable artifact bytes.
        storage.save(artifactId, new ByteArrayInputStream(pdf), "existing");

        WorkflowJob job = new WorkflowJob();
        job.id = jobId;
        job.type = WorkflowType.IMPORT_SINGLE;
        job.status = WorkflowStatus.PENDING;
        job.currentStage = WorkflowStage.TEXT_EXTRACTION.name();
        job.payload = "{\"tempInputRef\":\"missing-temp-ref\",\"originalFilename\":\"resumed.pdf\"}";
        job.submittedAt = Instant.now();
        QuarkusTransaction.requiringNew().run(job::persist);

        assertTrue(runner.claim(job.id));
        runner.run(job.id);

        WorkflowJob done = waitFor(job.id, WorkflowStatus.COMPLETED, Duration.ofSeconds(30));
        assertNotNull(done);
        assertEquals(WorkflowStatus.COMPLETED, done.status);
        assertEquals(WorkflowStage.COMPLETED.name(), done.currentStage);
        // Resumed from TEXT_EXTRACTION: storage must not create a second document.
        assertEquals(1, Document_.repo().count("title = ?1", "resumed.pdf"));
        waitForSearch(documentId, token);
    }

    @Test
    public void resumeFromStorageReusesExistingRowsAndStoredBytes() throws Exception {
        String token = "thebesstorage" + UUID.randomUUID().toString().replace("-", "");
        byte[] pdf = generatePdf(token);
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();

        QuarkusTransaction.requiringNew().run(() -> {
            Document doc = new Document();
            doc.id = documentId;
            doc.title = "storage-resume.pdf";
            doc.createdAt = Instant.now();
            doc.updatedAt = Instant.now();
            doc.persist();

            Artifact artifact = new Artifact();
            artifact.id = artifactId;
            artifact.documentId = documentId;
            artifact.storagePath = "storage:" + artifact.id;
            artifact.contentChecksum = "stale";
            artifact.createdAt = Instant.now();
            artifact.status = ArtifactState.AVAILABLE;
            artifact.originalFilename = "storage-resume.pdf";
            artifact.importProvenanceJson = "{\"mechanism\":\"WEB_UPLOAD\",\"importOperationId\":\"" + jobId + "\"}";
            artifact.persist();
        });
        // Temp input is gone; the artifact is already durable. A crash after STORAGE
        // committed checkpoints STORAGE and must resume without duplicating rows.
        storage.save(artifactId, new ByteArrayInputStream(pdf), "stale");

        WorkflowJob job = new WorkflowJob();
        job.id = jobId;
        job.type = WorkflowType.IMPORT_SINGLE;
        job.status = WorkflowStatus.PENDING;
        job.currentStage = WorkflowStage.STORAGE.name();
        job.payload = "{\"tempInputRef\":\"missing-temp-ref\",\"originalFilename\":\"storage-resume.pdf\"}";
        job.submittedAt = Instant.now();
        QuarkusTransaction.requiringNew().run(job::persist);

        assertTrue(runner.claim(job.id));
        runner.run(job.id);

        WorkflowJob done = waitFor(job.id, WorkflowStatus.COMPLETED, Duration.ofSeconds(30));
        assertNotNull(done);
        assertEquals(WorkflowStatus.COMPLETED, done.status);
        assertEquals(WorkflowStage.COMPLETED.name(), done.currentStage);
        assertEquals(
                1,
                Document_.repo().count("title = ?1", "storage-resume.pdf"),
                "resume from STORAGE must not duplicate the document");
        assertEquals(
                1,
                Artifact_.repo().count("importProvenanceJson LIKE ?1", "%\"" + jobId + "\"%"),
                "resume from STORAGE must not duplicate the artifact");

        Artifact artifact = Artifact_.repo().findById(artifactId);
        assertNotNull(artifact);
        assertEquals(documentId, artifact.documentId);
        assertEquals(ArtifactState.AVAILABLE, artifact.status);
        waitForSearch(documentId, token);
    }
}
