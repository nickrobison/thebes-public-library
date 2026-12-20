package com.nickrobison.tpl.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nickrobison.tpl.model.Artifact;
import com.nickrobison.tpl.model.ArtifactState;
import com.nickrobison.tpl.model.Document;
import com.nickrobison.tpl.workflow.ImportWorkflow.WorkflowException;
import com.nickrobison.tpl.workflow.WorkflowService;
import com.nickrobison.tpl.workflow.WorkflowType;
import io.opentelemetry.instrumentation.annotations.WithSpan;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.UUID;

/**
 * Persists the document/artifact rows for an import job and publishes the
 * artifact bytes through {@link ArtifactPublicationService}.
 *
 * <p>Kept in its own bean so the storage transaction boundary and Panache access
 * are isolated from the workflow orchestration (and can be mocked in component
 * tests).
 */
@ApplicationScoped
public class ArtifactImportService {

    private final ArtifactPublicationService publicationService;
    private final ObjectMapper objectMapper;

    public ArtifactImportService(ArtifactPublicationService publicationService, ObjectMapper objectMapper) {
        this.publicationService = publicationService;
        this.objectMapper = objectMapper;
    }

    public record Registration(UUID documentId, UUID artifactId) {
    }

    @RegisterForReflection
    public record ArtifactPhysicalMetadata(long size, String mimeType, String blake3) {
    }

    @RegisterForReflection
    public record ArtifactProvenance(String mechanism, UUID importOperationId) {
    }

    @WithSpan("import.storage")
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public Registration registerAndPublish(UUID jobId,
                                           WorkflowType jobType,
                                           UUID requestedDocumentId,
                                           String originalFilename,
                                           byte[] bytes,
                                           String blake3Hash) {
        ArtifactPhysicalMetadata physicalMetadata =
                new ArtifactPhysicalMetadata(bytes.length, "application/pdf", blake3Hash);
        String physicalMetadataJson = toJson(physicalMetadata);

        Artifact artifact = WorkflowService.findArtifactByJobProvenance(jobId);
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
            artifact.originalFilename = originalFilename;
            artifact.physicalMetadataJson = physicalMetadataJson;
        } else {
            if (requestedDocumentId != null) {
                target = Document.findById(requestedDocumentId);
                if (target == null) {
                    throw new WorkflowException("Document not found: " + requestedDocumentId);
                }
            } else {
                Document doc = new Document();
                doc.id = UUID.randomUUID();
                doc.title = originalFilename;
                doc.createdAt = Instant.now();
                doc.updatedAt = Instant.now();
                doc.persist();
                target = doc;
            }

            String mechanism = jobType == WorkflowType.ADD_ARTIFACT ? "ADD_ARTIFACT" : "WEB_UPLOAD";
            artifact = new Artifact();
            artifact.id = UUID.randomUUID();
            artifact.documentId = target.id;
            artifact.storagePath = "storage:" + artifact.id;
            artifact.contentChecksum = blake3Hash;
            artifact.createdAt = Instant.now();
            artifact.status = ArtifactState.PENDING;
            artifact.originalFilename = originalFilename;
            artifact.importProvenanceJson = toJson(new ArtifactProvenance(mechanism, jobId));
            artifact.physicalMetadataJson = physicalMetadataJson;
            artifact.persist();
        }

        target.updatedAt = Instant.now();
        target.persist();

        try {
            publicationService.publish(artifact, new ByteArrayInputStream(bytes), blake3Hash);
        } catch (Exception e) {
            throw new WorkflowException("Artifact publication failed: " + safeMessage(e), e);
        }
        return new Registration(target.id, artifact.id);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new WorkflowException("Failed to serialize artifact metadata: " + safeMessage(e), e);
        }
    }

    private static String safeMessage(Throwable failure) {
        if (failure == null) {
            return "Unknown error";
        }
        String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }
}
