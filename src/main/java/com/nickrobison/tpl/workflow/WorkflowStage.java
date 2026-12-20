package com.nickrobison.tpl.workflow;

/**
 * Durable stages of the import workflow, in execution order.
 */
public enum WorkflowStage {
    VALIDATION,
    STORAGE,
    VERIFICATION,
    TEXT_EXTRACTION,
    INDEXING,
    COMPLETED
}
