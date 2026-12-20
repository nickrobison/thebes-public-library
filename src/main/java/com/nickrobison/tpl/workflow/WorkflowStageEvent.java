package com.nickrobison.tpl.workflow;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable stage/status update emitted by a workflow and streamed to UI clients.
 */
public record WorkflowStageEvent(
        UUID jobId,
        WorkflowStage stage,
        WorkflowStatus status,
        String detail,
        Instant timestamp) {

    public boolean terminal() {
        return status == WorkflowStatus.COMPLETED || status == WorkflowStatus.FAILED;
    }
}
