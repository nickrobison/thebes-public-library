"use client";

import { X } from 'lucide-react';
import { CphButton, CphPanel } from '@nickrobison/colophon';

interface SelectionToolbarProps {
  selectedCount: number;
  onClear: () => void;
}

/**
 * Bulk action bar. The actions are framework placeholders for Phase 4
 * (collections, tags, export), so they render disabled rather than pretending
 * to work. Only clearing the selection is functional today.
 */
export function SelectionToolbar({ selectedCount, onClear }: SelectionToolbarProps) {
  if (selectedCount === 0) return null;

  return (
    <div data-testid="selection-toolbar">
      <CphPanel
        heading={<span data-testid="selection-count">{selectedCount} selected</span>}
      >
        <div className="flex flex-wrap items-center gap-cph-2">
          <span className="text-xs text-cph-ink-faint">Bulk actions arrive in Phase 4:</span>

          <CphButton variant="secondary" isDisabled className="cursor-not-allowed">
            Add to collection
          </CphButton>
          <CphButton variant="secondary" isDisabled className="cursor-not-allowed">
            Tag
          </CphButton>
          <CphButton variant="secondary" isDisabled className="cursor-not-allowed">
            Export
          </CphButton>

          <CphButton
            variant="icon"
            aria-label="Clear selection"
            data-testid="selection-clear"
            onClick={onClear}
            className="ml-auto"
          >
            <X aria-hidden="true" />
          </CphButton>
        </div>
      </CphPanel>
    </div>
  );
}