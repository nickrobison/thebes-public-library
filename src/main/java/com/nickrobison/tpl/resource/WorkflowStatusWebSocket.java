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
import io.smallrye.mutiny.subscription.MultiEmitter;
import org.jboss.logging.Logger;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
        return Multi.createFrom().emitter(emitter -> {
            final Object lock = new Object();
            final List<WorkflowStageEvent> buffered = new ArrayList<>();
            final boolean[] streaming = {false};
            final boolean[] terminated = {false};
            final AtomicReference<Cancellable> subscriptionRef = new AtomicReference<>();

            emitter.onTermination(() -> {
                synchronized (lock) {
                    terminated[0] = true;
                }
                Cancellable current = subscriptionRef.get();
                if (current != null) {
                    current.cancel();
                }
            });

            // Subscribe BEFORE reading the durable snapshot so events emitted while
            // the lookup runs are buffered instead of lost. Otherwise a fast job can
            // emit its terminal event in that window, leaving the client waiting
            // forever for an event that already happened.
            Cancellable cancellable = workflow.getStage(id).subscribe().with(
                    event -> {
                        synchronized (lock) {
                            if (terminated[0]) {
                                return;
                            }
                            if (!streaming[0]) {
                                buffered.add(event);
                                return;
                            }
                            if (emitEvent(emitter, event)) {
                                terminated[0] = true;
                                emitter.complete();
                            }
                        }
                    },
                    failure -> {
                        synchronized (lock) {
                            if (terminated[0]) {
                                return;
                            }
                            terminated[0] = true;
                            LOG.warnf(failure, "Workflow stream failed for job %s", id);
                            emitter.emit(errorJson("Workflow stream failed"));
                            emitter.complete();
                        }
                    });
            subscriptionRef.set(cancellable);

            Uni.createFrom().item(() -> loadSnapshot(id))
                    .runSubscriptionOn(Infrastructure.getDefaultWorkerPool())
                    .subscribe().with(outcome -> {
                        synchronized (lock) {
                            if (terminated[0]) {
                                return;
                            }
                            if (outcome.error() != null) {
                                terminated[0] = true;
                                emitter.emit(errorJson(outcome.error()));
                                emitter.complete();
                                return;
                            }
                            String snapshotJson = toJson(outcome.snapshot());
                            if (outcome.terminal()) {
                                terminated[0] = true;
                                emitter.emit(snapshotJson);
                                emitter.complete();
                                return;
                            }
                            emitter.emit(snapshotJson);
                            streaming[0] = true;
                            for (WorkflowStageEvent event : buffered) {
                                if (terminated[0]) {
                                    break;
                                }
                                if (emitEvent(emitter, event)) {
                                    terminated[0] = true;
                                    emitter.complete();
                                }
                            }
                            buffered.clear();
                        }
                    }, failure -> {
                        synchronized (lock) {
                            if (terminated[0]) {
                                return;
                            }
                            terminated[0] = true;
                            LOG.warnf(failure, "Failed to load workflow job %s for WebSocket", id);
                            emitter.emit(errorJson("Failed to load import job: " + id));
                            emitter.complete();
                        }
                    });
        });
    }

    /**
     * Emits an event. Returns true when the event is terminal and the caller must
     * mark the stream terminated and call {@code emitter.complete()}.
     * Must be called while holding the emitter's lock.
     */
    private boolean emitEvent(MultiEmitter<? super String> emitter, WorkflowStageEvent event) {
        String json = toJson(event);
        if (json != null) {
            emitter.emit(json);
        }
        return event.terminal();
    }

    @OnError
    void onError(Throwable error) {
        LOG.warnf(error, "Workflow status WebSocket error");
    }

    private SnapshotOutcome loadSnapshot(UUID id) {
        WorkflowJob job;
        try {
            job = workflowService.getStatus(id);
        } catch (Exception e) {
            LOG.warnf(e, "Failed to read workflow job %s for WebSocket", id);
            return SnapshotOutcome.error("Failed to load import job: " + id);
        }
        if (job == null) {
            return SnapshotOutcome.error("Import job not found: " + id);
        }
        WorkflowStatus status = job.status != null ? job.status : WorkflowStatus.PENDING;
        return new SnapshotOutcome(snapshot(job, status), isTerminal(status), null);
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

    private record SnapshotOutcome(WorkflowStageEvent snapshot, boolean terminal, String error) {
        static SnapshotOutcome error(String message) {
            return new SnapshotOutcome(null, true, message);
        }
    }
}
