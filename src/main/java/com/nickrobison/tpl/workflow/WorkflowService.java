package com.nickrobison.tpl.workflow;

import com.nickrobison.tpl.model.Artifact;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import java.time.Instant;
import java.util.UUID;

@ApplicationScoped
public class WorkflowService {

    private static final int MAX_FAILURE_REASON_LENGTH = 1000;

    @Transactional
    public void submit(WorkflowJob job) {
        job.persist();
    }

    @Transactional
    public WorkflowJob getStatus(UUID id) {
        return WorkflowJob.findById(id);
    }

    @Transactional
    public void retry(UUID id) {
        WorkflowJob job = WorkflowJob.findById(id);
        if (job != null) {
            job.status = WorkflowStatus.PENDING;
            job.completedAt = null;
            job.failureReason = null;
            job.retryCount = 0;
            job.persist();
        }
    }

    @Transactional
    public void markStage(UUID id, WorkflowStage stage) {
        WorkflowJob job = WorkflowJob.findById(id);
        if (job != null) {
            job.currentStage = stage.name();
            job.persist();
        }
    }

    @Transactional
    public void incrementRetry(UUID id) {
        WorkflowJob job = WorkflowJob.findById(id);
        if (job != null) {
            job.retryCount++;
            job.persist();
        }
    }

    @Transactional
    public void markCompleted(UUID id) {
        WorkflowJob job = WorkflowJob.findById(id);
        if (job != null) {
            job.currentStage = WorkflowStage.COMPLETED.name();
            job.status = WorkflowStatus.COMPLETED;
            job.completedAt = Instant.now();
            job.failureReason = null;
            job.persist();
        }
    }

    @Transactional
    public void markFailed(UUID id, String failureReason) {
        WorkflowJob job = WorkflowJob.findById(id);
        if (job != null) {
            job.status = WorkflowStatus.FAILED;
            job.failureReason = truncate(failureReason);
            job.persist();
        }
    }

    /**
     * Resolves the document created/attached by a job. Used when a job resumes
     * after the storage stage and in-memory state is no longer available.
     */
    @Transactional
    public UUID findDocumentIdByJobProvenance(UUID jobId) {
        Artifact artifact = findArtifactByJobProvenance(jobId);
        return artifact != null ? artifact.documentId : null;
    }

    @Transactional
    public UUID findArtifactIdByJobProvenance(UUID jobId) {
        Artifact artifact = findArtifactByJobProvenance(jobId);
        return artifact != null ? artifact.id : null;
    }

    private static Artifact findArtifactByJobProvenance(UUID jobId) {
        if (jobId == null) {
            return null;
        }
        return Artifact.find(
                "importProvenanceJson LIKE ?1",
                "%\"importOperationId\":\"" + jobId + "\"%").firstResult();
    }

    private static String truncate(String failureMessage) {
        if (failureMessage == null) {
            return "Unknown workflow failure";
        }
        if (failureMessage.length() <= MAX_FAILURE_REASON_LENGTH) {
            return failureMessage;
        }
        return failureMessage.substring(0, MAX_FAILURE_REASON_LENGTH);
    }
}
