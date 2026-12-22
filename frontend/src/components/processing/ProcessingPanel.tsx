"use client";

import React, { useState } from 'react';
import { notify } from '@nickrobison/colophon-notifications';
import { CphBadge, CphDisclosure, type CphBadgeTone } from '@nickrobison/colophon';
import type { ProcessingHistoryItem } from '../../types/document';

type WorkflowStatus = 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED';

interface ProcessingStage {
  name: string;
  status: 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED';
  startTime?: string;
  endTime?: string;
  output?: unknown;
  error?: string;
}

type ProcessingHistory = Omit<ProcessingHistoryItem, 'stages'> & {
  stages: ProcessingStage[];
};

interface ProcessingPanelProps {
  documentId: string;
}

export function ProcessingPanel({ documentId }: ProcessingPanelProps) {
  const [isExpanded, setIsExpanded] = useState(false);
  const [processingHistory, setProcessingHistory] = useState<ProcessingHistory[]>([]);
  const [isLoading, setIsLoading] = useState(false);

  const fetchProcessingHistory = async () => {
    setIsLoading(true);
    try {
      const response = await fetch(`/api/v1/documents/${documentId}/processing-history`);
      if (response.ok) {
        const data = (await response.json()) as ProcessingHistory[];
        // Guard against unexpected stage shapes so one bad row cannot blank the panel.
        setProcessingHistory(
          data.map((run) => ({ ...run, stages: Array.isArray(run.stages) ? run.stages : [] }))
        );
      } else {
        notify.error('Failed to load processing history');
      }
    } catch (error) {
      notify.error('Failed to load processing history');
    } finally {
      setIsLoading(false);
    }
  };

  const STATUS_LABELS: Record<WorkflowStatus, string> = {
    PENDING: 'Pending',
    RUNNING: 'Running',
    COMPLETED: 'Completed',
    FAILED: 'Failed',
  };

  const STATUS_BADGE_TONES: Record<WorkflowStatus, CphBadgeTone> = {
    PENDING: 'neutral',
    RUNNING: 'orange',
    COMPLETED: 'sage',
    FAILED: 'error',
  };

  const getStatusBadge = (status: string) => {
    // Fall back to a neutral badge for unexpected values rather than throwing.
    const tone = STATUS_BADGE_TONES[status as WorkflowStatus] ?? 'neutral';
    return <CphBadge tone={tone}>{STATUS_LABELS[status as WorkflowStatus] ?? status}</CphBadge>;
  };

  const formatDate = (dateString: string) => {
    return new Date(dateString).toLocaleString();
  };

  return (
    <div
      data-testid="processing-panel"
      data-expanded={isExpanded}
      className="rounded-lg border border-cph-line bg-cph-paper shadow-sm"
    >
      <CphDisclosure
        title="Processing History"
        isExpanded={isExpanded}
        onExpandedChange={(expanded) => {
          if (expanded && !isExpanded) fetchProcessingHistory();
          setIsExpanded(expanded);
        }}
        meta={
          <span className="flex items-center gap-2 text-sm text-cph-ink-soft">
            {processingHistory.length > 0 && <span>({processingHistory.length} runs)</span>}
            {isLoading && (
              <span
                aria-label="Loading processing history"
                className="h-4 w-4 animate-spin rounded-full border-b-2 border-cph-accent"
              />
            )}
          </span>
        }
      >
        {isExpanded && (
        <div className="p-4">
          {processingHistory.length === 0 ? (
            <div className="py-8 text-center text-cph-ink-soft">
              <p>No processing history available</p>
            </div>
          ) : (
            <div className="space-y-4">
              {processingHistory.map((run) => (
                <div key={run.id} className="rounded-lg border border-cph-line bg-cph-paper p-4">
                  <div className="mb-3 flex items-center justify-between">
                    <div className="flex items-center space-x-3">
                      <span className="font-medium text-cph-ink">{run.type}</span>
                      {getStatusBadge(run.status)}
                      <span className="text-sm text-cph-ink-soft">Retry: {run.retryCount}</span>
                    </div>
                    <div className="text-sm text-cph-ink-soft">
                      Submitted: {formatDate(run.submittedAt)}
                    </div>
                  </div>

                  <div className="mb-3 grid grid-cols-1 gap-4 md:grid-cols-2">
                    <div>
                      <span className="text-sm font-medium text-cph-ink-soft">Current Stage:</span>
                      <p className="text-sm text-cph-ink">{run.currentStage}</p>
                    </div>
                    {run.completedAt && (
                      <div>
                        <span className="text-sm font-medium text-cph-ink-soft">Completed:</span>
                        <p className="text-sm text-cph-ink">{formatDate(run.completedAt)}</p>
                      </div>
                    )}
                    {run.failureReason && (
                      <div className="md:col-span-2">
                        <span className="text-sm font-medium text-cph-error">Failure Reason:</span>
                        <p className="text-sm text-cph-error">{run.failureReason}</p>
                      </div>
                    )}
                  </div>

                  {run.stages && run.stages.length > 0 && (
                    <div>
                      <span className="text-sm font-medium text-cph-ink-soft">Stages:</span>
                      <div className="mt-2 space-y-2">
                        {run.stages.map((stage, index) => (
                          <div key={index} className="flex items-center space-x-3 rounded bg-cph-paper-deep p-2">
                            <span className="w-24 text-sm font-medium text-cph-ink">{stage.name}</span>
                            <div className="flex items-center space-x-2">
                              <CphBadge
                                tone={
                                  stage.status === 'COMPLETED'
                                    ? 'sage'
                                    : stage.status === 'RUNNING'
                                      ? 'orange'
                                      : stage.status === 'FAILED'
                                        ? 'error'
                                        : 'neutral'
                                }
                              >
                                {stage.status}
                              </CphBadge>
                              {stage.startTime && (
                                <span className="text-xs text-cph-ink-soft">
                                  Started: {formatDate(stage.startTime)}
                                </span>
                              )}
                              {stage.endTime && (
                                <span className="text-xs text-cph-ink-soft">
                                  Ended: {formatDate(stage.endTime)}
                                </span>
                              )}
                            </div>
                            {stage.error && (
                              <div className="ml-auto">
                                <span className="text-xs text-cph-error">Error: {stage.error}</span>
                              </div>
                            )}
                          </div>
                        ))}
                      </div>
                    </div>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>
        )}
      </CphDisclosure>
    </div>
  );
}