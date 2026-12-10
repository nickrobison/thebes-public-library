"use client";

import { CphMenu } from '@nickrobison/colophon';

interface BulkActionButtonProps {
  items: Array<{ id: string; filename: string; originalFilename: string }>;
  onAction: (action: string, itemIds: string[]) => void;
}

const BULK_ACTIONS = [
  { id: 'view', label: 'View' },
  { id: 'download', label: 'Download' },
  { id: 'metadata', label: 'Metadata' },
  { id: 'processing', label: 'Processing History' },
] as const;

export function BulkActionButton({ items, onAction }: BulkActionButtonProps) {
  const handleAction = (action: string) => {
    onAction(action, items.map((item) => item.id));
  };

  return (
    <CphMenu
      label="Bulk Actions"
      items={BULK_ACTIONS}
      onAction={handleAction}
    >
      Bulk Actions
    </CphMenu>
  );
}
