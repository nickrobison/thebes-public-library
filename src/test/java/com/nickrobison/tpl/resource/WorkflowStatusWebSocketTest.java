package com.nickrobison.tpl.resource;

import com.nickrobison.tpl.workflow.Workflow;
import com.nickrobison.tpl.workflow.WorkflowJob;
import com.nickrobison.tpl.workflow.WorkflowService;
import com.nickrobison.tpl.workflow.WorkflowStage;
import com.nickrobison.tpl.workflow.WorkflowStageEvent;
import com.nickrobison.tpl.workflow.WorkflowStatus;
import io.quarkus.test.InjectMock;
import io.quarkus.test.component.QuarkusComponentTest;
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@QuarkusComponentTest
public class WorkflowStatusWebSocketTest {

    @Inject
    WorkflowStatusWebSocket endpoint;

    @InjectMock
    Workflow workflow;

    @InjectMock
    WorkflowService workflowService;

    @Test
    public void buffersEventsEmittedWhileSnapshotLoads() throws Exception {
        UUID jobId = UUID.randomUUID();
        BroadcastProcessor<WorkflowStageEvent> stageEvents = BroadcastProcessor.create();
        when(workflow.getStage(jobId)).thenReturn(stageEvents);

        CountDownLatch lookupStarted = new CountDownLatch(1);
        CountDownLatch releaseLookup = new CountDownLatch(1);
        when(workflowService.getStatus(jobId)).thenAnswer(invocation -> {
            lookupStarted.countDown();
            if (!releaseLookup.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out waiting to release snapshot lookup");
            }
            WorkflowJob job = new WorkflowJob();
            job.id = jobId;
            job.status = WorkflowStatus.PENDING;
            job.currentStage = WorkflowStage.VALIDATION.name();
            return job;
        });

        CompletableFuture<List<WorkflowStatusMessage>> collected = endpoint.onOpen(jobId.toString())
                .collect().asList()
                .subscribe().asCompletionStage();

        try {
            assertTrue(lookupStarted.await(5, TimeUnit.SECONDS), "snapshot lookup should start");
            // Publish a terminal event while the snapshot read is still in flight.
            stageEvents.onNext(new WorkflowStageEvent(
                    jobId, WorkflowStage.INDEXING, WorkflowStatus.COMPLETED, "Workflow completed", Instant.now()));
        } finally {
            releaseLookup.countDown();
        }

        List<WorkflowStatusMessage> messages = collected.get(10, TimeUnit.SECONDS);
        assertEquals(2, messages.size(), "expected snapshot followed by buffered terminal event: " + messages);
        WorkflowStatusMessage snapshot = messages.get(0);
        assertEquals(jobId, snapshot.jobId());
        assertEquals(WorkflowStatus.PENDING, snapshot.status());
        assertNull(snapshot.error());
        WorkflowStatusMessage terminal = messages.get(1);
        assertEquals(WorkflowStatus.COMPLETED, terminal.status());
        assertEquals(WorkflowStage.INDEXING, terminal.stage());
        assertNull(terminal.error());
    }

    @Test
    public void unknownJobReturnsConcreteErrorPayload() {
        UUID jobId = UUID.randomUUID();
        when(workflow.getStage(jobId)).thenReturn(BroadcastProcessor.create());
        when(workflowService.getStatus(any())).thenReturn(null);

        List<WorkflowStatusMessage> messages = endpoint.onOpen(jobId.toString())
                .collect().asList()
                .await().indefinitely();

        assertEquals(1, messages.size());
        assertNull(messages.get(0).status());
        assertTrue(messages.get(0).error().contains("not found"), messages.get(0).error());
    }

    @Test
    public void invalidJobIdReturnsConcreteErrorPayload() {
        List<WorkflowStatusMessage> messages = endpoint.onOpen("not-a-uuid")
                .collect().asList()
                .await().indefinitely();

        assertEquals(1, messages.size());
        assertTrue(messages.get(0).error().contains("Invalid job id"), messages.get(0).error());
    }
}
