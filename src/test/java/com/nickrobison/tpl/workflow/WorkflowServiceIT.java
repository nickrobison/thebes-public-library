package com.nickrobison.tpl.workflow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

@QuarkusTest
public class WorkflowServiceIT {

    @Inject
    WorkflowService service;

    @Test
    @Transactional
    public void testSubmitAndRead() {
        WorkflowJob job = new WorkflowJob();
        job.id = UUID.randomUUID();
        job.status = WorkflowStatus.PENDING;
        job.submittedAt = Instant.now();
        service.submit(job);
        // Restart-resilience: job state preserved in PG
        WorkflowJob reloaded = WorkflowJob_.repo().findById(job.id);
        assertEquals(WorkflowStatus.PENDING, reloaded.status);
    }

    @Test
    @Transactional
    public void testRetryResetsJobState() {
        WorkflowJob job = new WorkflowJob();
        job.id = UUID.randomUUID();
        job.status = WorkflowStatus.FAILED;
        job.failureReason = "boom";
        job.retryCount = 3;
        job.submittedAt = Instant.now();
        service.submit(job);

        service.retry(job.id);

        WorkflowJob reloaded = WorkflowJob_.repo().findById(job.id);
        assertEquals(WorkflowStatus.PENDING, reloaded.status);
        assertNull(reloaded.failureReason);
        assertEquals(0, reloaded.retryCount);
    }

    @Test
    @Transactional
    public void requeueRunningJobsRecoversInterruptedImportsOnly() {
        UUID importId = UUID.randomUUID();
        UUID bulkId = UUID.randomUUID();

        WorkflowJob importJob = new WorkflowJob();
        importJob.id = importId;
        importJob.type = WorkflowType.IMPORT_SINGLE;
        importJob.status = WorkflowStatus.RUNNING;
        importJob.currentStage = WorkflowStage.TEXT_EXTRACTION.name();
        importJob.submittedAt = Instant.now();
        importJob.persist();

        WorkflowJob bulkJob = new WorkflowJob();
        bulkJob.id = bulkId;
        bulkJob.type = WorkflowType.IMPORT_BULK;
        bulkJob.status = WorkflowStatus.RUNNING;
        bulkJob.submittedAt = Instant.now();
        bulkJob.persist();

        WorkflowJob_.repo().flush();

        int requeued = service.requeueRunningJobs();
        assertTrue(requeued >= 1);
        WorkflowJob_.repo().getSession().clear();

        WorkflowJob recovered = WorkflowJob_.repo().findById(importId);
        assertEquals(WorkflowStatus.PENDING, recovered.status);
        assertEquals(WorkflowStage.TEXT_EXTRACTION.name(), recovered.currentStage);
        WorkflowJob untouchedBulk = WorkflowJob_.repo().findById(bulkId);
        assertEquals(WorkflowStatus.RUNNING, untouchedBulk.status);
    }
}
