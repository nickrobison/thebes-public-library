package com.nickrobison.tpl.workflow;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * In-process hot stream of workflow stage events.
 *
 * <p>Subscribers filter by job id. Publishing is best-effort: a broken subscriber
 * must never fail a durable workflow job.
 */
@ApplicationScoped
public class WorkflowEventBus {

    private static final Logger LOG = Logger.getLogger(WorkflowEventBus.class);

    private final BroadcastProcessor<WorkflowStageEvent> processor = BroadcastProcessor.create();
    // BroadcastProcessor does not serialize concurrent publishers; guard downstream
    // onNext calls with a mutex.
    private final ReentrantLock publishLock = new ReentrantLock();

    public void publish(WorkflowStageEvent event) {
        if (event == null || event.jobId() == null) {
            return;
        }
        publishLock.lock();
        try {
            processor.onNext(event);
        } catch (Throwable t) {
            LOG.warnf(t, "Failed to publish workflow event for job %s", event.jobId());
        } finally {
            publishLock.unlock();
        }
    }

    public Multi<WorkflowStageEvent> stream(UUID jobId) {
        if (jobId == null) {
            return Multi.createFrom().empty();
        }
        return processor.filter(event -> jobId.equals(event.jobId()));
    }
}
