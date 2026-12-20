package com.nickrobison.tpl.search;

import static org.awaitility.Awaitility.await;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@QuarkusTest
class ElasticIndexIT {

    @Inject
    ElasticIndex index;

    @Test
    void createIndexIsIdempotentAndPersistSearchable() {
        index.createIndex().await().indefinitely();
        index.createIndex().await().indefinitely();

        UUID documentId = UUID.randomUUID();
        String token = "elasticindex" + UUID.randomUUID().toString().replace("-", "");
        index.persist(new FTSEntry(documentId, Map.of(), "content " + token))
                .await()
                .indefinitely();

        await().atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(250))
                .until(() -> {
                    List<UUID> found =
                            index.search(token).collect().asList().await().indefinitely();
                    return found.contains(documentId);
                });
    }
}
