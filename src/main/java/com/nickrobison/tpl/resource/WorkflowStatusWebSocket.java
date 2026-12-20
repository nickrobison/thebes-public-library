package com.nickrobison.tpl.resource;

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
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Per-job live status WebSocket.
 *
 * <p>Sends the durable snapshot on connect, then streams stage events until a
 * terminal status (COMPLETED/FAILED). Unknown/invalid job ids receive an error
 * message and the stream completes.
 */
@ApplicationScoped
@WebSocket(path = "/api/v1/imports/{jobId}/stream")
public class WorkflowStatusWebSocket {

    private static final Logger LOG = Logger.getLogger(WorkflowStatusWebSocket.class);

    private final Workflow workflow;
    private final WorkflowService workflowService;

    public WorkflowStatusWebSocket(Workflow workflow, WorkflowService workflowService) {
        this.workflow = workflow;
        this.workflowService = workflowService;
    }

    @OnOpen
    public Multi<WorkflowStatusMessage> onOpen(@PathParam("jobId") String jobId) {
        // WebSockets Next @PathParam parameters must be String; parse the UUID here.
        final UUID id;
        try {
            id = UUID.fromString(jobId);
        } catch (Exception _) {
            return Multi.createFrom().item(WorkflowStatusMessage.error("Invalid job id: " + jobId));
        }
        return Multi.createFrom().emitter(emitter -> new StatusStream(id, emitter).start());
    }

    @OnError
    void onError(Throwable error) {
        LOG.warnf(error, "Workflow status WebSocket error");
    }

    private record SnapshotOutcome(WorkflowStatusMessage snapshot, boolean terminal, String error) {
        static SnapshotOutcome error(String message) {
            return new SnapshotOutcome(null, true, message);
        }
    }

    /**
     * Per-connection stream state. Keeps the lock/emitter/buffer coordination in
     * small focused methods instead of one large lambda.
     */
    private final class StatusStream {

        private final UUID jobId;
        private final MultiEmitter<? super WorkflowStatusMessage> emitter;
        private final Object lock = new Object();
        private final List<WorkflowStageEvent> buffered = new ArrayList<>();
        private final AtomicReference<Cancellable> subscriptionRef = new AtomicReference<>();
        private boolean streaming;
        private boolean terminated;

        private StatusStream(UUID jobId, MultiEmitter<? super WorkflowStatusMessage> emitter) {
            this.jobId = jobId;
            this.emitter = emitter;
        }

        private void start() {
            emitter.onTermination(this::onTermination);
            subscribeToStageEvents();
            loadSnapshotAsync();
        }

        private void onTermination() {
            synchronized (lock) {
                terminated = true;
            }
            Cancellable current = subscriptionRef.get();
            if (current != null) {
                current.cancel();
            }
        }

        private void subscribeToStageEvents() {
            // Subscribe BEFORE reading the durable snapshot so events emitted while
            // the lookup runs are buffered instead of lost. Otherwise a fast job can
            // emit its terminal event in that window, leaving the client waiting
            // forever for an event that already happened.
            Cancellable cancellable = workflow.getStage(jobId).subscribe().with(this::onEvent, this::onStreamFailure);
            subscriptionRef.set(cancellable);
        }

        private void onEvent(WorkflowStageEvent event) {
            synchronized (lock) {
                if (terminated) {
                    return;
                }
                if (!streaming) {
                    buffered.add(event);
                    return;
                }
                emitOrComplete(event);
            }
        }

        private void onStreamFailure(Throwable failure) {
            synchronized (lock) {
                if (terminated) {
                    return;
                }
                terminated = true;
                LOG.warnf(failure, "Workflow stream failed for job %s", jobId);
                fail("Workflow stream failed");
            }
        }

        private void loadSnapshotAsync() {
            Uni.createFrom()
                    .item(this::loadSnapshot)
                    .runSubscriptionOn(Infrastructure.getDefaultWorkerPool())
                    .subscribe()
                    .with(this::onSnapshot, this::onSnapshotFailure);
        }

        private SnapshotOutcome loadSnapshot() {
            WorkflowJob job;
            try {
                job = workflowService.getStatus(jobId);
            } catch (Exception e) {
                LOG.warnf(e, "Failed to read workflow job %s for WebSocket", jobId);
                return SnapshotOutcome.error("Failed to load import job: " + jobId);
            }
            if (job == null) {
                return SnapshotOutcome.error("Import job not found: " + jobId);
            }
            WorkflowStatus status = job.status != null ? job.status : WorkflowStatus.PENDING;
            return new SnapshotOutcome(snapshot(job, status), isTerminal(status), null);
        }

        private WorkflowStatusMessage snapshot(WorkflowJob job, WorkflowStatus status) {
            WorkflowStage stage = ImportWorkflow.parseStageOrNull(job.currentStage);
            if (stage == null) {
                stage = status == WorkflowStatus.COMPLETED ? WorkflowStage.COMPLETED : WorkflowStage.VALIDATION;
            }
            String detail = switch (status) {
                case PENDING -> "Queued";
                case RUNNING -> "Running";
                case COMPLETED -> "Workflow completed";
                case FAILED ->
                    job.failureReason != null && !job.failureReason.isBlank() ? job.failureReason : "Workflow failed";
            };
            return WorkflowStatusMessage.snapshot(job.id, stage, status, detail);
        }

        private static boolean isTerminal(WorkflowStatus status) {
            return status == WorkflowStatus.COMPLETED || status == WorkflowStatus.FAILED;
        }

        private void onSnapshot(SnapshotOutcome outcome) {
            synchronized (lock) {
                if (terminated) {
                    return;
                }
                if (outcome.error() != null) {
                    terminated = true;
                    fail(outcome.error());
                    return;
                }
                if (outcome.terminal()) {
                    terminated = true;
                    emitter.emit(outcome.snapshot());
                    emitter.complete();
                    return;
                }
                deliverSnapshotAndBuffered(outcome.snapshot());
            }
        }

        private void onSnapshotFailure(Throwable failure) {
            synchronized (lock) {
                if (terminated) {
                    return;
                }
                terminated = true;
                LOG.warnf(failure, "Failed to load workflow job %s for WebSocket", jobId);
                fail("Failed to load import job: " + jobId);
            }
        }

        private void deliverSnapshotAndBuffered(WorkflowStatusMessage snapshot) {
            emitter.emit(snapshot);
            streaming = true;
            for (WorkflowStageEvent event : buffered) {
                if (terminated) {
                    break;
                }
                emitOrComplete(event);
            }
            buffered.clear();
        }

        private void emitOrComplete(WorkflowStageEvent event) {
            emitter.emit(WorkflowStatusMessage.from(event));
            if (event.terminal()) {
                terminated = true;
                emitter.complete();
            }
        }

        private void fail(String message) {
            emitter.emit(WorkflowStatusMessage.error(message));
            emitter.complete();
        }
    }
}
