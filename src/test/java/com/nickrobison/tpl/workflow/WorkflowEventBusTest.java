package com.nickrobison.tpl.workflow;

import io.smallrye.mutiny.subscription.Cancellable;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

public class WorkflowEventBusTest {

    @Test
    public void streamsOnlyEventsForRequestedJob() throws Exception {
        WorkflowEventBus bus = new WorkflowEventBus();
        UUID jobOne = UUID.randomUUID();
        UUID jobTwo = UUID.randomUUID();
        List<WorkflowStageEvent> jobOneEvents = new CopyOnWriteArrayList<>();
        List<WorkflowStageEvent> jobTwoEvents = new CopyOnWriteArrayList<>();
        CountDownLatch jobOneLatch = new CountDownLatch(2);
        CountDownLatch jobTwoLatch = new CountDownLatch(1);

        Cancellable first = bus.stream(jobOne).subscribe().with(event -> {
            jobOneEvents.add(event);
            jobOneLatch.countDown();
        });
        Cancellable second = bus.stream(jobTwo).subscribe().with(event -> {
            jobTwoEvents.add(event);
            jobTwoLatch.countDown();
        });

        bus.publish(new WorkflowStageEvent(jobOne, WorkflowStage.VALIDATION,
                WorkflowStatus.RUNNING, "started", Instant.now()));
        bus.publish(new WorkflowStageEvent(jobTwo, WorkflowStage.STORAGE,
                WorkflowStatus.RUNNING, "started", Instant.now()));
        bus.publish(new WorkflowStageEvent(jobOne, WorkflowStage.COMPLETED,
                WorkflowStatus.COMPLETED, "done", Instant.now()));

        assertTrue(jobOneLatch.await(5, TimeUnit.SECONDS));
        assertTrue(jobTwoLatch.await(5, TimeUnit.SECONDS));
        first.cancel();
        second.cancel();

        assertEquals(2, jobOneEvents.size());
        assertTrue(jobOneEvents.stream().allMatch(event -> jobOne.equals(event.jobId())));
        assertEquals(WorkflowStage.VALIDATION, jobOneEvents.get(0).stage());
        assertEquals(WorkflowStage.COMPLETED, jobOneEvents.get(1).stage());
        assertEquals(1, jobTwoEvents.size());
        assertEquals(jobTwo, jobTwoEvents.get(0).jobId());
    }

    @Test
    public void publishIgnoresNullOrMalformedEventsAndEmptyStream() {
        WorkflowEventBus bus = new WorkflowEventBus();
        assertDoesNotThrow(() -> bus.publish(null));
        assertDoesNotThrow(() -> bus.publish(new WorkflowStageEvent(null, WorkflowStage.VALIDATION,
                WorkflowStatus.RUNNING, null, Instant.now())));

        List<WorkflowStageEvent> received = new CopyOnWriteArrayList<>();
        bus.stream(null).subscribe().with(received::add);
        assertTrue(received.isEmpty());
    }
}
