package com.nickrobison.tpl.resource;

import static org.junit.jupiter.api.Assertions.*;

import com.nickrobison.tpl.temp.TempInput;
import com.nickrobison.tpl.workflow.WorkflowJob;
import com.nickrobison.tpl.workflow.WorkflowJobRunner;
import com.nickrobison.tpl.workflow.WorkflowStatus;
import com.nickrobison.tpl.workflow.WorkflowType;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

@QuarkusTest
class WorkflowStatusWebSocketIT {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    @Inject
    WorkflowJobRunner runner;

    @Inject
    TempInput tempInput;

    @TestHTTPResource("/")
    URI baseUri;

    private static byte[] generatePdf() throws Exception {
        try (PDDocument doc = new PDDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.save(out);
            return out.toByteArray();
        }
    }

    private URI streamUri(String jobId) {
        int port = baseUri.getPort() > 0 ? baseUri.getPort() : 8081;
        return URI.create("ws://localhost:" + port + "/api/v1/imports/" + jobId + "/stream");
    }

    private static final class CollectingListener implements WebSocket.Listener {
        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        private final StringBuilder partial = new StringBuilder();

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            partial.append(data);
            if (last) {
                messages.add(partial.toString());
                partial.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            // Test assertions inspect received messages; errors surface as missing messages.
        }
    }

    private WebSocket connect(URI uri, CollectingListener listener) {
        return HttpClient.newHttpClient()
                .newWebSocketBuilder()
                .buildAsync(uri, listener)
                .join();
    }

    @Test
    void streamsStageEventsUntilCompleted() throws Exception {
        byte[] pdf = generatePdf();
        String ref = tempInput.store(new ByteArrayInputStream(pdf));
        WorkflowJob job = new WorkflowJob();
        job.id = UUID.randomUUID();
        job.type = WorkflowType.IMPORT_SINGLE;
        job.status = WorkflowStatus.PENDING;
        job.payload = "{\"tempInputRef\":\"" + ref + "\",\"originalFilename\":\"live.pdf\"}";
        job.submittedAt = Instant.now();
        QuarkusTransaction.requiringNew().run(job::persist);

        CollectingListener listener = new CollectingListener();
        WebSocket socket = connect(streamUri(job.id.toString()), listener);
        try {
            String snapshotMessage = listener.messages.poll(5, TimeUnit.SECONDS);
            assertNotNull(snapshotMessage, "expected initial status snapshot");
            JsonNode snapshot = MAPPER.readTree(snapshotMessage);
            assertEquals(job.id.toString(), snapshot.path("jobId").asText());
            assertEquals("PENDING", snapshot.path("status").asText());

            assertTrue(runner.claim(job.id));
            runner.run(job.id);

            List<JsonNode> events = new ArrayList<>();
            events.add(snapshot);
            long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(25);
            boolean sawTerminal = false;
            while (System.currentTimeMillis() < deadline && !sawTerminal) {
                String message = listener.messages.poll(300, TimeUnit.MILLISECONDS);
                if (message == null) {
                    continue;
                }
                JsonNode event = MAPPER.readTree(message);
                events.add(event);
                if ("COMPLETED".equals(event.path("status").asText())) {
                    sawTerminal = true;
                }
            }
            assertTrue(sawTerminal, "expected terminal COMPLETED event, got: " + events);

            Set<String> stages = new HashSet<>();
            boolean sawFailed = false;
            for (JsonNode event : events) {
                if (event.has("stage")) {
                    stages.add(event.path("stage").asText());
                }
                if ("FAILED".equals(event.path("status").asText())) {
                    sawFailed = true;
                }
            }
            assertFalse(sawFailed, "valid job must not emit FAILED: " + events);
            assertTrue(
                    stages.containsAll(List.of(
                            "VALIDATION", "STORAGE", "VERIFICATION", "TEXT_EXTRACTION", "INDEXING", "COMPLETED")),
                    "missing stages, saw: " + stages);
        } finally {
            if (!socket.isOutputClosed()) {
                socket.abort();
            }
        }
    }

    @Test
    void unknownJobReturnsErrorPayload() throws Exception {
        CollectingListener listener = new CollectingListener();
        WebSocket socket = connect(streamUri(UUID.randomUUID().toString()), listener);
        try {
            String message = listener.messages.poll(5, TimeUnit.SECONDS);
            assertNotNull(message, "expected error payload for unknown job");
            JsonNode error = MAPPER.readTree(message);
            assertTrue(error.path("error").asText().contains("not found"), message);
        } finally {
            socket.abort();
        }
    }

    @Test
    void invalidJobIdReturnsErrorPayload() throws Exception {
        CollectingListener listener = new CollectingListener();
        WebSocket socket = connect(streamUri("not-a-uuid"), listener);
        try {
            String message = listener.messages.poll(5, TimeUnit.SECONDS);
            assertNotNull(message, "expected error payload for invalid job id");
            JsonNode error = MAPPER.readTree(message);
            assertTrue(error.path("error").asText().contains("Invalid job id"), message);
        } finally {
            socket.abort();
        }
    }
}
