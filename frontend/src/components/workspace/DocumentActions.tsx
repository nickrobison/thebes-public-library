"use client";

import { MoreVertical } from 'lucide-react';
import { CphMenu } from '@nickrobison/colophon';

interface DocumentActionsProps {
  /** Invoked when "Edit Metadata" is chosen. */
  onEditMetadata?: () => void;
  /** Invoked when "View Processing History" is chosen. */
  onViewProcessingHistory?: () => void;
  /** Invoked when "Add Artifact" is chosen. */
  onAddArtifact?: () => void;
}

const ACTIONS = [
  { id: 'edit-metadata', label: 'Edit Metadata' },
  { id: 'view-processing', label: 'View Processing History' },
  { id: 'add-artifact', label: 'Add Artifact' },
] as const;

export function DocumentActions({
  onEditMetadata,
  onViewProcessingHistory,
  onAddArtifact,
}: DocumentActionsProps) {
  const handleAction = (action: string) => {
    switch (action) {
      case 'edit-metadata':
        onEditMetadata?.();
        break;
      case 'view-processing':
        onViewProcessingHistory?.();
        break;
      case 'add-artifact':
        onAddArtifact?.();
        break;
    }
  };

  return (
    <CphMenu
      aria-label="Document Actions"
      label="Document Actions"
      items={ACTIONS}
      onAction={handleAction}
      triggerVariant="icon"
    >
      <MoreVertical className="h-4 w-4" aria-hidden />
    </CphMenu>
  );
}
