"use client";

import React, { useState } from 'react';

interface BulkActionButtonProps {
  items: Array<{ id: string; filename: string; originalFilename: string }>;
  onAction: (action: string, itemIds: string[]) => void;
}

export function BulkActionButton({ items, onAction }: BulkActionButtonProps) {
  const [isOpen, setIsOpen] = useState(false);
  
  const handleAction = (action: string) => {
    const itemIds = items.map(item => item.id);
    onAction(action, itemIds);
    setIsOpen(false);
  };
  
  return (
    <div className="relative inline-block">
      <button
        onClick={() => setIsOpen(!isOpen)}
        className="px-3 py-1 border border-cph-line bg-cph-paper text-cph-ink rounded-lg hover:bg-cph-paper-deep transition-colors text-sm"
      >
        Bulk Actions ▾
      </button>
      
      {isOpen && (
        <div className="absolute right-0 mt-2 w-48 rounded-lg border border-cph-line bg-cph-paper shadow-lg z-10">
          <div className="py-1">
            <button
              onClick={() => handleAction('view')}
              className="block w-full text-left px-4 py-2 text-sm text-cph-ink-soft hover:bg-cph-paper-deep"
            >
              View
            </button>
            <button
              onClick={() => handleAction('download')}
              className="block w-full text-left px-4 py-2 text-sm text-cph-ink-soft hover:bg-cph-paper-deep"
            >
              Download
            </button>
            <button
              onClick={() => handleAction('metadata')}
              className="block w-full text-left px-4 py-2 text-sm text-cph-ink-soft hover:bg-cph-paper-deep"
            >
              Metadata
            </button>
            <button
              onClick={() => handleAction('processing')}
              className="block w-full text-left px-4 py-2 text-sm text-cph-ink-soft hover:bg-cph-paper-deep"
            >
              Processing History
            </button>
          </div>
        </div>
      )}
    </div>
  );
}