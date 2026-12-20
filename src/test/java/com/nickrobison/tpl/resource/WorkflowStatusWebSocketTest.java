package com.nickrobison.tpl.resource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nickrobison.tpl.workflow.Workflow;
import com.nickrobison.tpl.workflow.WorkflowEventBus;
import com.nickrobison.tpl.workflow.WorkflowJob;
import com.nickrobison.tpl.workflow.WorkflowService;
import com.nickrobison.tpl.workflow.WorkflowStage;
import com.nickrobison.tpl.workflow.WorkflowStageEvent;
import com.nickrobison.tpl.workflow.WorkflowStatus;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class WorkflowStatusWebSocketTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    @Test
    public void buffersEventsEmittedWhileSnapshotLoads() throws Exception {
        UUID jobId = UUID.randomUUID();
        WorkflowEventBus bus = new WorkflowEventBus();
        Workflow workflow = new Workflow() {
            @Override
            public Integer getVersion() {
                return 1;
            }

            @Override
            public Uni<WorkflowStatus> getStatus(UUID id) {
                return Uni.createFrom().nullItem();
            }

            @Override
            public Multi<WorkflowStageEvent> getStage(UUID id) {
                return bus.stream(id);
            }

            @Override
            public Uni<String> process(UUID id) {
                return Uni.createFrom().item("");
            }
        };

        CountDownLatch lookupStarted = new CountDownLatch(1);
        CountDownLatch releaseLookup = new CountDownLatch(1);
        WorkflowService service = new WorkflowService() {
            @Override
            public WorkflowJob getStatus(UUID id) {
                lookupStarted.countDown();
                try {
                    if (!releaseLookup.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to release snapshot lookup");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                WorkflowJob job = new WorkflowJob();
                job.id = id;
                job.status = WorkflowStatus.PENDING;
                job.currentStage = WorkflowStage.VALIDATION.name();
                return job;
            }
        };

        WorkflowStatusWebSocket endpoint = new WorkflowStatusWebSocket(workflow, service, MAPPER);
        CompletableFuture<List<String>> collected = endpoint.onOpen(jobId.toString())
                .collect().asList()
                .subscribe().asCompletionStage();

        try {
            assertTrue(lookupStarted.await(5, TimeUnit.SECONDS), "snapshot lookup should start");
            // Publish a terminal event while the snapshot read is still in flight.
            bus.publish(new WorkflowStageEvent(
                    jobId, WorkflowStage.INDEXING, WorkflowStatus.COMPLETED, "Workflow completed", Instant.now()));
        } finally {
            releaseLookup.countDown();
        }

        List<String> messages = collected.get(10, TimeUnit.SECONDS);
        assertEquals(2, messages.size(), "expected snapshot followed by buffered terminal event: " + messages);
        JsonNode snapshot = MAPPER.readTree(messages.get(0));
        assertEquals("PENDING", snapshot.path("status").asText());
        JsonNode terminal = MAPPER.readTree(messages.get(1));
        assertEquals("COMPLETED", terminal.path("status").asText());
        assertEquals("INDEXING", terminal.path("stage").asText());
    }
}
