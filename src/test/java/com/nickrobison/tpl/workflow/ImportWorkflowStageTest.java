package com.nickrobison.tpl.workflow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class ImportWorkflowStageTest {

    @Test
    public void stageOrderCoversFullPipeline() {
        WorkflowStage stage = WorkflowStage.VALIDATION;
        WorkflowStage[] expected = {
                WorkflowStage.VALIDATION,
                WorkflowStage.STORAGE,
                WorkflowStage.VERIFICATION,
                WorkflowStage.TEXT_EXTRACTION,
                WorkflowStage.INDEXING,
                WorkflowStage.COMPLETED
        };
        for (WorkflowStage expectedStage : expected) {
            assertEquals(expectedStage, stage);
            stage = ImportWorkflow.nextStage(stage);
        }
        assertEquals(WorkflowStage.COMPLETED, ImportWorkflow.nextStage(WorkflowStage.COMPLETED));
    }

    @Test
    public void startStageHandlesRestartAndIndexingResume() {
        assertEquals(WorkflowStage.VALIDATION, ImportWorkflow.resolveStartStage(null));
        assertEquals(WorkflowStage.VALIDATION, ImportWorkflow.resolveStartStage(""));
        assertEquals(WorkflowStage.VALIDATION, ImportWorkflow.resolveStartStage("RESTART"));
        assertEquals(WorkflowStage.VALIDATION, ImportWorkflow.resolveStartStage("bogus"));
        assertEquals(WorkflowStage.STORAGE, ImportWorkflow.resolveStartStage("storage"));
        assertEquals(WorkflowStage.VERIFICATION, ImportWorkflow.resolveStartStage("VERIFICATION"));
        assertEquals(WorkflowStage.TEXT_EXTRACTION, ImportWorkflow.resolveStartStage("TEXT_EXTRACTION"));
        assertEquals(WorkflowStage.TEXT_EXTRACTION, ImportWorkflow.resolveStartStage("INDEXING"));
        assertEquals(WorkflowStage.VALIDATION, ImportWorkflow.resolveStartStage("COMPLETED"));
    }

    @Test
    public void eventTerminalFlagMatchesTerminalStatuses() {
        assertTrue(new WorkflowStageEvent(null, WorkflowStage.COMPLETED,
                WorkflowStatus.COMPLETED, null, null).terminal());
        assertTrue(new WorkflowStageEvent(null, WorkflowStage.VALIDATION,
                WorkflowStatus.FAILED, null, null).terminal());
        assertFalse(new WorkflowStageEvent(null, WorkflowStage.VALIDATION,
                WorkflowStatus.PENDING, null, null).terminal());
        assertFalse(new WorkflowStageEvent(null, WorkflowStage.VALIDATION,
                WorkflowStatus.RUNNING, null, null).terminal());
    }
}
