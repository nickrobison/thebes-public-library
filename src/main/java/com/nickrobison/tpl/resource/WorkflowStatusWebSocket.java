package com.nickrobison.tpl.resource;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nickrobison.tpl.workflow.ImportWorkflow;
import com.nickrobison.tpl.workflow.Workflow;
import com.nickrobison.tpl.workflow.WorkflowJob;
import com.nickrobison.tpl.workflow.WorkflowService;
import com.nickrobison.tpl.workflow.WorkflowStage;
import com.nickrobison.tpl.workflow.WorkflowStageEvent;
import com.nickrobison.tpl.workflow.WorkflowStatus;
import io.quarkus.websockets.next.OnError;
import io.quarkus.websockets.next.OnOpen;
import io.quarkus.websockets.next.PathParam;
import io.quarkus.websockets.next.WebSocket;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import io.smallrye.mutiny.subscription.Cancellable;
import org.jboss.logging.Logger;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Per-job live status WebSocket.
 *
 * <p>Sends the durable snapshot on connect, then streams stage events until a
 * terminal status (COMPLETED/FAILED). Unknown/invalid job ids receive a JSON
 * error object and the stream completes.
 */
@WebSocket(path = "/api/v1/imports/{jobId}/stream")
public class WorkflowStatusWebSocket {

    private static final Logger LOG = Logger.getLogger(WorkflowStatusWebSocket.class);

    private final Workflow workflow;
    private final WorkflowService workflowService;
    private final ObjectMapper objectMapper;

    public WorkflowStatusWebSocket(Workflow workflow, WorkflowService workflowService, ObjectMapper objectMapper) {
        this.workflow = workflow;
        this.workflowService = workflowService;
        this.objectMapper = objectMapper;
    }

    @OnOpen
    public Multi<String> onOpen(@PathParam("jobId") String jobId) {
        final UUID id;
        try {
            id = UUID.fromString(jobId);
        } catch (Exception e) {
            return Multi.createFrom().item(errorJson("Invalid job id: " + jobId));
        }
        Uni<Multi<String>> lookup = Uni.createFrom().item(() -> {
            WorkflowJob job;
            try {
                job = workflowService.getStatus(id);
            } catch (Exception e) {
                LOG.warnf(e, "Failed to read workflow job %s for WebSocket", id);
                return Multi.createFrom().item(errorJson("Failed to load import job: " + id));
            }
            if (job == null) {
                return Multi.createFrom().item(errorJson("Import job not found: " + id));
            }
            WorkflowStatus status = job.status != null ? job.status : WorkflowStatus.PENDING;
            WorkflowStageEvent snapshot = snapshot(job, status);
            if (isTerminal(status)) {
                return Multi.createFrom().item(toJson(snapshot));
            }
            Multi<String> initial = Multi.createFrom().item(toJson(snapshot));
            return Multi.createBy().concatenating().streams(initial, liveEvents(id));
        }).runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
        return lookup.onItem().transformToMulti(events -> events);
    }

    @OnError
    void onError(Throwable error) {
        LOG.warnf(error, "Workflow status WebSocket error");
    }

    private Multi<String> liveEvents(UUID jobId) {
        return Multi.createFrom().emitter(emitter -> {
            AtomicReference<Cancellable> subscription = new AtomicReference<>();
            emitter.onTermination(() -> {
                Cancellable current = subscription.get();
                if (current != null) {
                    current.cancel();
                }
            });
            Cancellable cancellable = workflow.getStage(jobId).subscribe().with(
                    event -> {
                        String json = toJson(event);
                        if (json != null) {
                            emitter.emit(json);
                        }
                        if (event.terminal()) {
                            emitter.complete();
                        }
                    },
                    failure -> {
                        LOG.warnf(failure, "Workflow stream failed for job %s", jobId);
                        emitter.emit(errorJson("Workflow stream failed"));
                        emitter.complete();
                    });
            subscription.set(cancellable);
        });
    }

    private WorkflowStageEvent snapshot(WorkflowJob job, WorkflowStatus status) {
        WorkflowStage stage = ImportWorkflow.parseStageOrNull(job.currentStage);
        if (stage == null) {
            stage = status == WorkflowStatus.COMPLETED ? WorkflowStage.COMPLETED : WorkflowStage.VALIDATION;
        }
        String detail = switch (status) {
            case PENDING -> "Queued";
            case RUNNING -> "Running";
            case COMPLETED -> "Workflow completed";
            case FAILED -> job.failureReason != null && !job.failureReason.isBlank()
                    ? job.failureReason : "Workflow failed";
        };
        return new WorkflowStageEvent(job.id, stage, status, detail, Instant.now());
    }

    private static boolean isTerminal(WorkflowStatus status) {
        return status == WorkflowStatus.COMPLETED || status == WorkflowStatus.FAILED;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            LOG.errorf(e, "Failed to serialize WebSocket payload");
            return errorJson("Failed to serialize workflow status");
        }
    }

    private String errorJson(String message) {
        try {
            return objectMapper.writeValueAsString(Map.of("error", message));
        } catch (JsonProcessingException e) {
            return "{\"error\":\"Workflow status unavailable\"}";
        }
    }
}
