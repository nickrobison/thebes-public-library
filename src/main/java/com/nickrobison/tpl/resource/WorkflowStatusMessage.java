package com.nickrobison.tpl.resource;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.nickrobison.tpl.workflow.WorkflowStage;
import com.nickrobison.tpl.workflow.WorkflowStageEvent;
import com.nickrobison.tpl.workflow.WorkflowStatus;
import io.quarkus.runtime.annotations.RegisterForReflection;

import java.time.Instant;
import java.util.UUID;

/**
 * Concrete WebSocket payload for live import status. Serialized by the Quarkus
 * WebSockets Next JSON codec; null fields are omitted so error messages stay
 * {@code {"error":"..."}} while stage events keep their full shape.
 */
@RegisterForReflection
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WorkflowStatusMessage(
        UUID jobId,
        WorkflowStage stage,
        WorkflowStatus status,
        String detail,
        Instant timestamp,
        String error) {

    public static WorkflowStatusMessage from(WorkflowStageEvent event) {
        return new WorkflowStatusMessage(
                event.jobId(), event.stage(), event.status(), event.detail(), event.timestamp(), null);
    }

    public static WorkflowStatusMessage snapshot(UUID jobId, WorkflowStage stage, WorkflowStatus status, String detail) {
        return new WorkflowStatusMessage(jobId, stage, status, detail, Instant.now(), null);
    }

    public static WorkflowStatusMessage error(String message) {
        return new WorkflowStatusMessage(null, null, null, null, null, message);
    }

    public boolean terminal() {
        return status == WorkflowStatus.COMPLETED || status == WorkflowStatus.FAILED;
    }
}
