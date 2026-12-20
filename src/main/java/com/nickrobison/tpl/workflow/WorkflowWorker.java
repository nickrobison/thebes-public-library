package com.nickrobison.tpl.workflow;

import io.quarkus.runtime.StartupEvent;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

import java.util.List;
import java.util.UUID;

/**
 * Drains the durable job queue.
 *
 * <p>Jobs are written by the REST layer and were previously never executed: nothing
 * referenced {@link ImportWorkflow}, so uploads stayed PENDING forever and no artifact
 * ever reached AVAILABLE. This poller hands queued jobs to {@link WorkflowJobRunner}.
 */
@ApplicationScoped
public class WorkflowWorker {

    private static final Logger LOG = Logger.getLogger(WorkflowWorker.class);
    private static final int BATCH_SIZE = 10;

    private final WorkflowJobRunner jobRunner;
    private final WorkflowService workflowService;

    public WorkflowWorker(WorkflowJobRunner jobRunner, WorkflowService workflowService) {
        this.jobRunner = jobRunner;
        this.workflowService = workflowService;
    }

    /**
     * Restart recovery: jobs left RUNNING by the previous process go back on the
     * queue so the poller resumes them from their persisted stage.
     */
    void onStart(@Observes StartupEvent ignored) {
        int requeued = workflowService.requeueRunningJobs();
        if (requeued > 0) {
            LOG.infof("Requeued %d interrupted workflow job(s) after restart", requeued);
        }
    }

    @Scheduled(
            every = "${thebes.workflow.poll-interval:2s}",
            concurrentExecution = ConcurrentExecution.SKIP,
            identity = "workflow-worker")
    void poll() {
        for (UUID jobId : queuedJobIds()) {
            if (jobRunner.claim(jobId)) {
                LOG.debugf("claimed workflow job %s", jobId);
                jobRunner.run(jobId);
            }
        }
    }

    @Transactional
    List<UUID> queuedJobIds() {
        List<WorkflowJob> queued = WorkflowJob_.repo()
                .find(
                        "status = ?1 and (type = ?2 or type = ?3) order by submittedAt asc",
                        WorkflowStatus.PENDING,
                        WorkflowType.IMPORT_SINGLE,
                        WorkflowType.ADD_ARTIFACT)
                .pages()
                .page(0, BATCH_SIZE)
                .list();
        return queued.stream().map(job -> job.id).toList();
    }
}
