package com.nickrobison.tpl.bulkimport;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BulkImportPayload(String sourceDir, boolean recursive) {
}
