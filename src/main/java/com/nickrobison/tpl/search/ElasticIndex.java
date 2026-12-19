package com.nickrobison.tpl.search;

import co.elastic.clients.elasticsearch.ElasticsearchAsyncClient;
import co.elastic.clients.elasticsearch._types.query_dsl.QueryBuilders;
import co.elastic.clients.elasticsearch.core.IndexRequest;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.search.HitsMetadata;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Objects;
import java.util.UUID;

@ApplicationScoped
public class ElasticIndex implements LibraryIndex {

    private static final String FST_INDEX = "thebes_fts";
    private static final String FTS_FIELD = "content";

    private final ElasticsearchAsyncClient client;

    public ElasticIndex(ElasticsearchAsyncClient client) {
        this.client = client;
    }

    @Override
    public Uni<Void> createIndex() {
        return Uni.createFrom().failure(new UnsupportedOperationException("Index creation not yet supported"));
    }

    @Override
    public Uni<Void> persist(FTSEntry entry) {
        final IndexRequest<Object> request = IndexRequest.of(b -> b.index(FST_INDEX)
                .id(entry.id().toString())
                .document(entry));

        return Uni.createFrom().completionStage(client.index(request).minimalCompletionStage())
                .onItem().transformToUni(response -> {
                    // TODO: Handle response?
                    return Uni.createFrom().voidItem();
                });
    }

    @Override
    public Multi<UUID> search(String query) {
        final SearchRequest request = SearchRequest.of(b -> b
                .index(FST_INDEX)
                .query(QueryBuilders.match().field(FTS_FIELD).query(query).build()._toQuery()));

        return Uni.createFrom().completionStage(client.search(request, FTSEntry.class).minimalCompletionStage())
                .onItem()
                .transformToMulti(ftsEntrySearchResponse -> {
                    final HitsMetadata<FTSEntry> hits = ftsEntrySearchResponse.hits();
                    return Multi.createFrom().items(hits.hits().stream())
                            .onItem()
                            .transform(hit -> Objects.requireNonNull(hit.source()).id());
                });
    }
}
