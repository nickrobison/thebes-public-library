package com.nickrobison.tpl.search;

import co.elastic.clients.elasticsearch.ElasticsearchAsyncClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.query_dsl.QueryBuilders;
import co.elastic.clients.elasticsearch.core.IndexRequest;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.search.HitsMetadata;
import io.opentelemetry.instrumentation.annotations.WithSpan;
import io.quarkus.runtime.StartupEvent;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.jboss.logging.Logger;

import java.util.Objects;
import java.util.UUID;

@ApplicationScoped
public class ElasticIndex implements LibraryIndex {

    private static final Logger LOG = Logger.getLogger(ElasticIndex.class);
    private static final String FST_INDEX = "thebes_fts";
    private static final String FTS_FIELD = "content";

    private final ElasticsearchAsyncClient client;

    public ElasticIndex(ElasticsearchAsyncClient client) {
        this.client = client;
    }

    void onStart(@Observes StartupEvent ignored) {
        try {
            createIndex().await().indefinitely();
            LOG.infof("Elasticsearch index %s ready", FST_INDEX);
        } catch (Exception e) {
            LOG.errorf(
                    e,
                    "Failed to initialize Elasticsearch index %s; indexing stages will fail until it is available",
                    FST_INDEX);
        }
    }

    @Override
    public Uni<Void> createIndex() {
        return Uni.createFrom()
                .deferred(() -> Uni.createFrom()
                        .completionStage(() ->
                                client.indices().exists(e -> e.index(FST_INDEX)).minimalCompletionStage()))
                .onItem()
                .transformToUni(exists -> {
                    if (exists != null && exists.value()) {
                        return Uni.createFrom().voidItem();
                    }
                    return Uni.createFrom()
                            .completionStage(() -> client.indices()
                                    .create(c -> c.index(FST_INDEX)
                                            .mappings(m -> m.properties("id", p -> p.keyword(k -> k))
                                                    .properties(FTS_FIELD, p -> p.text(t -> t))
                                                    .properties("tags", p -> p.flattened(f -> f))))
                                    .minimalCompletionStage())
                            .onItem()
                            .transformToUni(response -> Uni.createFrom().voidItem())
                            .onFailure()
                            .recoverWithUni(failure -> {
                                if (isAlreadyExists(failure)) {
                                    return Uni.createFrom().voidItem();
                                }
                                return Uni.createFrom()
                                        .failure(new RuntimeException(
                                                "Failed to create Elasticsearch index " + FST_INDEX, failure));
                            });
                })
                .runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
    }

    private static boolean isAlreadyExists(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof ElasticsearchException esException && esException.error() != null) {
                String type = esException.error().type();
                if ("resource_already_exists_exception".equals(type) || "index_already_exists_exception".equals(type)) {
                    return true;
                }
            }
            String message = current.getMessage();
            if (message != null
                    && (message.contains("resource_already_exists_exception")
                            || message.contains("index_already_exists_exception"))) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    @WithSpan("import.indexing")
    @Override
    public Uni<Void> persist(FTSEntry entry) {
        return Uni.createFrom()
                .deferred(() -> {
                    final IndexRequest<Object> request = IndexRequest.of(
                            b -> b.index(FST_INDEX).id(entry.id().toString()).document(entry));

                    return Uni.createFrom()
                            .completionStage(client.index(request).minimalCompletionStage())
                            .onItem()
                            .transformToUni(response -> Uni.createFrom().voidItem());
                })
                .runSubscriptionOn(Infrastructure.getDefaultWorkerPool());
    }

    @Override
    public Multi<UUID> search(String query) {
        return Multi.createFrom().deferred(() -> {
            final SearchRequest request = SearchRequest.of(b -> b.index(FST_INDEX)
                    .query(QueryBuilders.match()
                            .field(FTS_FIELD)
                            .query(query)
                            .build()
                            ._toQuery()));

            return Uni.createFrom()
                    .completionStage(client.search(request, FTSEntry.class).minimalCompletionStage())
                    .onItem()
                    .transformToMulti(ftsEntrySearchResponse -> {
                        final HitsMetadata<FTSEntry> hits = ftsEntrySearchResponse.hits();
                        return Multi.createFrom()
                                .items(hits.hits().stream())
                                .onItem()
                                .transform(hit ->
                                        Objects.requireNonNull(hit.source()).id());
                    });
        });
    }
}
