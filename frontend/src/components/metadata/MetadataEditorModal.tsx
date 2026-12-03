"use client";

import React, { useState, useEffect } from 'react';
import { notify } from '@nickrobison/colophon-notifications';
import { CphButton, CphDialog } from '@nickrobison/colophon';
import { CphField } from '@nickrobison/colophon-forms';

interface MetadataEditorModalProps {
  isOpen: boolean;
  onClose: () => void;
  initialData: BibliographicFields;
  onSave: (data: BibliographicFields) => void;
}

export interface BibliographicFields {
  title: string;
  authors: string;
  pubYear: string;
  journal: string;
  volume: string;
  issue: string;
  pages: string;
  doi: string;
  version: number;
}

export function MetadataEditorModal({ isOpen, onClose, initialData, onSave }: MetadataEditorModalProps) {
  const [formData, setFormData] = useState<BibliographicFields>(initialData);
  const [hasChanges, setHasChanges] = useState(false);

  useEffect(() => {
    setFormData(initialData);
    setHasChanges(false);
  }, [initialData, isOpen]);

  const handleChange = (field: keyof BibliographicFields, value: string) => {
    setFormData(prev => ({
      ...prev,
      [field]: value
    }));
    setHasChanges(true);
  };

  const handleSave = () => {
    onSave(formData);
    notify.success('Metadata saved successfully');
    setHasChanges(false);
  };

  const handleClose = () => {
    if (hasChanges) {
      if (confirm('You have unsaved changes. Are you sure you want to close?')) {
        onClose();
      }
    } else {
      onClose();
    }
  };

  return (
    <CphDialog
      isOpen={isOpen}
      onOpenChange={(open) => {
        if (!open) handleClose();
      }}
      title="Edit Bibliographic Metadata"
      size="lg"
    >
      <div className="p-6">
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div className="space-y-4">
            <CphField
              label="Title"
              value={formData.title}
              onChange={(value) => handleChange('title', value)}
            />
            <CphField
              label="Authors"
              value={formData.authors}
              onChange={(value) => handleChange('authors', value)}
            />
            <CphField
              label="Publication Year"
              value={formData.pubYear}
              onChange={(value) => handleChange('pubYear', value)}
            />
            <CphField
              label="Journal"
              value={formData.journal}
              onChange={(value) => handleChange('journal', value)}
            />
          </div>

          <div className="space-y-4">
            <CphField
              label="Volume"
              value={formData.volume}
              onChange={(value) => handleChange('volume', value)}
            />
            <CphField
              label="Issue"
              value={formData.issue}
              onChange={(value) => handleChange('issue', value)}
            />
            <CphField
              label="Pages"
              value={formData.pages}
              onChange={(value) => handleChange('pages', value)}
            />
            <CphField
              label="DOI"
              value={formData.doi}
              onChange={(value) => handleChange('doi', value)}
            />
          </div>
        </div>

        <div className="mt-6 pt-4 border-t border-cph-line flex justify-end space-x-3">
          <CphButton variant="secondary" onClick={handleClose} className="w-auto">
            Cancel
          </CphButton>
          <CphButton variant="primary" isDisabled={!hasChanges} onClick={handleSave} className="w-auto">
            Save Changes
          </CphButton>
        </div>
      </div>
    </CphDialog>
  );
}
