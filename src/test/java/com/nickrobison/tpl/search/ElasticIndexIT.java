package com.nickrobison.tpl.search;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
public class ElasticIndexIT {

    @Inject
    ElasticIndex index;

    @Test
    public void createIndexIsIdempotentAndPersistSearchable() {
        index.createIndex().await().indefinitely();
        index.createIndex().await().indefinitely();

        UUID documentId = UUID.randomUUID();
        String token = "elasticindex" + UUID.randomUUID().toString().replace("-", "");
        index.persist(new FTSEntry(documentId, Map.of(), "content " + token)).await().indefinitely();

        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            List<UUID> found = index.search(token).collect().asList().await().indefinitely();
            if (found.contains(documentId)) {
                return;
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertTrue(false, "persisted entry should be searchable");
    }
}
