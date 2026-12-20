package com.nickrobison.tpl.search;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;

import java.util.UUID;

public interface LibraryIndex {
    Uni<Void> createIndex();

    Uni<Void> persist(FTSEntry entry);

    Multi<UUID> search(String query);
}
