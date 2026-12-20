package com.nickrobison.tpl.workflow;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.quarkus.runtime.annotations.RegisterForReflection;

import java.util.UUID;

/**
 * Typed payload stored in {@link WorkflowJob#payload}.
 *
 * <p>Unknown properties are ignored so payloads for other job types (for example
 * bulk parents with {@code sourceDir}/{@code recursive}) remain deserializable.
 */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WorkflowPayload(
        String tempInputRef,
        String originalFilename,
        UUID documentId,
        UUID parentId) {

    public static WorkflowPayload upload(String tempInputRef, String originalFilename) {
        return new WorkflowPayload(tempInputRef, originalFilename, null, null);
    }

    public static WorkflowPayload addArtifact(UUID documentId, String tempInputRef, String originalFilename) {
        return new WorkflowPayload(tempInputRef, originalFilename, documentId, null);
    }

    public static WorkflowPayload bulkChild(String tempInputRef, String originalFilename, UUID parentId) {
        return new WorkflowPayload(tempInputRef, originalFilename, null, parentId);
    }
}
