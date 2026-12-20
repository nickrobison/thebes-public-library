package com.nickrobison.tpl.workflow;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;

import java.util.UUID;

public interface Workflow {

    Integer getVersion();

    /**
     * Generic durable status for a job (queued/running/completed/failed).
     * Emits {@code null} when the job does not exist.
     */
    Uni<WorkflowStatus> getStatus(UUID jobId);

    /**
     * Live, per-job stream of workflow-dependent stage transitions.
     */
    Multi<WorkflowStageEvent> getStage(UUID jobId);

    /**
     * Executes the workflow for the supplied job id. On success emits the extracted text.
     */
    Uni<String> process(UUID jobId);
}
