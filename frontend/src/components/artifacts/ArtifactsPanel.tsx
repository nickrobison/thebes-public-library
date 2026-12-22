"use client";

import React, { useEffect, useState } from 'react';
import { notify } from '@nickrobison/colophon-notifications';
import { CphButton, CphDialog, CphMeter, CphProcessingBadge } from '@nickrobison/colophon';
import { useArtifacts } from '../../hooks/useArtifacts';
import { useMultiSelect } from '../../hooks/useMultiSelect';
import { AddArtifactDialog } from './AddArtifactDialog';
import { SelectionToolbar } from '../library/SelectionToolbar';
import { BulkActionButton } from '../library/BulkActionButton';

interface ArtifactsPanelProps {
  documentId: string;
}

type ArtifactStatus = 'PENDING' | 'PROCESSING' | 'COMPLETED' | 'FAILED';

/** Artifact/workflow state -> `CphProcessingBadge` stage. */
const toProcessingStage = (status: string): 'pending' | 'available' | 'failed' => {
  switch (status) {
    case 'COMPLETED':
      return 'available';
    case 'FAILED':
      return 'failed';
    case 'PENDING':
    case 'PROCESSING':
    default:
      return 'pending';
  }
};

export function ArtifactsPanel({ documentId }: ArtifactsPanelProps) {
  const [isUploadDialogOpen, setIsUploadDialogOpen] = useState(false);
  const { artifacts, isLoading, error, uploadArtifact, isUploading } = useArtifacts(documentId);

  // Side effects belong in an effect: a render branch would double-toast under
  // StrictMode.
  useEffect(() => {
    if (error) {
      notify.error('Failed to load artifacts');
    }
  }, [error]);

  const {
    selected,
    toggleSelect,
    clearSelection,
    isSelected,
    selectedItems,
  } = useMultiSelect({
    items: artifacts,
    getItemId: (artifact) => artifact.id,
  });

  if (isLoading) {
    return (
      <div className="rounded-lg border border-cph-line bg-cph-paper-raised p-6">
        <div className="animate-pulse space-y-4">
          <div className="h-4 w-3/4 rounded bg-cph-paper-deep"></div>
          <div className="h-4 w-1/2 rounded bg-cph-paper-deep"></div>
          <div className="h-4 w-2/3 rounded bg-cph-paper-deep"></div>
        </div>
      </div>
    );
  }

  if (error) {
    return (
      <div className="rounded-lg border border-cph-line bg-cph-paper-raised p-6">
        <div className="text-cph-error">Error loading artifacts</div>
      </div>
    );
  }

  const preferredArtifacts = artifacts.filter(a => a.isPreferred);
  const additionalArtifacts = artifacts.filter(a => !a.isPreferred);

  return (
    <div data-testid="artifacts-panel" className="rounded-lg border border-cph-line bg-cph-paper-raised p-6">
      <div className="mb-6 flex items-center justify-between">
        <h2 className="text-xl font-semibold text-cph-ink">Artifacts</h2>
        <div className="flex items-center space-x-3">
          {selected.size > 0 && (
            <SelectionToolbar selectedCount={selected.size} onClear={clearSelection} />
          )}
          <CphButton
            onClick={() => setIsUploadDialogOpen(true)}
            isDisabled={isUploading}
          >
            {isUploading ? 'Uploading...' : 'Add Artifact'}
          </CphButton>
        </div>
      </div>

      {selected.size > 0 && (
        <div className="mb-4 rounded-lg bg-cph-accent-soft p-3">
          <div className="flex items-center justify-between">
            <span className="text-sm text-cph-accent-dark">
              {selected.size} item{selected.size !== 1 ? 's' : ''} selected
            </span>
            <BulkActionButton
              items={selectedItems()}
              onAction={(action) => {
                // Phase 4: real bulk actions land with the collections work.
                notify.info(`${action} action on ${selected.size} items`);
              }}
            />
          </div>
        </div>
      )}

      {preferredArtifacts.length > 0 && (
        <div className="mb-6">
          <h3 className="mb-3 text-lg font-medium text-cph-ink">Preferred Artifacts</h3>
          <div className="space-y-2">
            {preferredArtifacts.map((artifact) => (
              <ArtifactRow
                key={artifact.id}
                artifact={artifact}
                isSelected={isSelected(artifact.id)}
                onToggle={() => toggleSelect(artifact.id)}
              />
            ))}
          </div>
        </div>
      )}

      {additionalArtifacts.length > 0 && (
        <div>
          <h3 className="mb-3 text-lg font-medium text-cph-ink">Additional Artifacts</h3>
          <div className="space-y-2">
            {additionalArtifacts.map((artifact) => (
              <ArtifactRow
                key={artifact.id}
                artifact={artifact}
                isSelected={isSelected(artifact.id)}
                onToggle={() => toggleSelect(artifact.id)}
              />
            ))}
          </div>
        </div>
      )}

      {artifacts.length === 0 && (
        <div className="py-12 text-center">
          <div className="mb-4 text-cph-ink-soft">No artifacts found</div>
          <CphButton onClick={() => setIsUploadDialogOpen(true)}>
            Add First Artifact
          </CphButton>
        </div>
      )}

      <AddArtifactDialog
        isOpen={isUploadDialogOpen}
        onClose={() => setIsUploadDialogOpen(false)}
        onUpload={uploadArtifact}
        documentId={documentId}
      />
    </div>
  );
}

interface ArtifactRowProps {
  artifact: {
    id: string;
    originalFilename: string;
    filename: string;
    fileSize: number;
    mimeType: string;
    status: ArtifactStatus;
    isPreferred?: boolean;
    processingProgress?: number;
    createdAt: string;
  };
  isSelected: boolean;
  onToggle: () => void;
}

function formatFileSize(bytes: number) {
  if (bytes < 1024) return bytes + ' B';
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB';
  return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
}

function ArtifactRow({ artifact, isSelected, onToggle }: ArtifactRowProps) {
  return (
    <div
      className={`flex cursor-pointer items-center justify-between rounded-lg border p-3 transition-colors hover:bg-cph-paper-deep ${
        isSelected ? 'border-cph-accent bg-cph-accent-soft' : 'border-cph-line'
      }`}
      onClick={onToggle}
    >
      <div className="flex items-center space-x-3">
        <input
          type="checkbox"
          checked={isSelected}
          onChange={onToggle}
          onClick={(event) => event.stopPropagation()}
          className="h-4 w-4 rounded border-cph-line"
          aria-label={`Select ${artifact.originalFilename}`}
        />
        <div className="flex-1">
          <div className="flex items-center space-x-2">
            <span className="font-medium text-cph-ink">{artifact.originalFilename}</span>
            <span className="text-sm text-cph-ink-soft">({artifact.filename})</span>
            {artifact.isPreferred && (
              <span className="rounded-full bg-cph-accent-soft px-2 py-1 text-xs text-cph-accent-dark">
                Preferred
              </span>
            )}
          </div>
          <div className="mt-1 text-sm text-cph-ink-soft">
            {formatFileSize(artifact.fileSize)} • {artifact.mimeType} • {new Date(artifact.createdAt).toLocaleDateString()}
          </div>
        </div>
      </div>
      <div className="flex items-center space-x-4">
        <CphProcessingBadge
          status={toProcessingStage(artifact.status)}
          label={artifact.status}
        />
        {artifact.processingProgress !== undefined && (
          <CphMeter
            value={artifact.processingProgress}
            max={100}
            compact
            ariaLabel={`Processing progress for ${artifact.originalFilename}`}
          />
        )}
      </div>
    </div>
  );
}
