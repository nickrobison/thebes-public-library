package com.nickrobison.tpl.workflow;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;

import java.util.UUID;

public interface Workflow {

    Integer getVersion();

    Uni<String> getStatus();

    Multi<String> getStage();

    Uni<String> process(UUID documentId);
}
