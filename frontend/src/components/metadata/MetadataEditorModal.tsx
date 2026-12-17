"use client";

import { useState } from 'react';
import { CphButton, CphDialog } from '@nickrobison/colophon';
import { CphField, useCphField, useCphForm } from '@nickrobison/colophon-forms';
import { useFormIsDirty } from './useFormIsDirty';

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

interface MetadataEditorModalProps {
  isOpen: boolean;
  onClose: () => void;
  initialData: BibliographicFields;
  onSave: (data: BibliographicFields) => void;
}

/**
 * Full-edit dialog for a document's bibliographic metadata.
 *
 * Fields are bound to a TanStack form through `useCphForm`, so the save action
 * stays explicit (disabled until the form is dirty). Closing with unsaved edits
 * surfaces a shared unsaved-changes overlay built on `CphDialog` rather than a
 * native `confirm`, matching the panel's guard.
 */
export function MetadataEditorModal({ isOpen, onClose, initialData, onSave }: MetadataEditorModalProps) {
  const [showUnsavedChanges, setShowUnsavedChanges] = useState(false);

  const { form } = useCphForm<BibliographicFields>({
    defaultValues: initialData,
    onSubmit: async (values) => {
      onSave(values);
    },
    explicitSave: true,
  });

  const isDirty = useFormIsDirty(form);

  const title = useCphField(form, 'title');
  const authors = useCphField(form, 'authors');
  const pubYear = useCphField(form, 'pubYear');
  const journal = useCphField(form, 'journal');
  const volume = useCphField(form, 'volume');
  const issue = useCphField(form, 'issue');
  const pages = useCphField(form, 'pages');
  const doi = useCphField(form, 'doi');

  const requestClose = () => {
    if (isDirty) {
      setShowUnsavedChanges(true);
      return;
    }
    onClose();
  };

  const handleSave = () => {
    void form.handleSubmit();
  };

  return (
    <>
      <CphDialog
        isOpen={isOpen}
        onOpenChange={(open) => {
          if (!open) requestClose();
        }}
        title="Edit Bibliographic Metadata"
        size="lg"
      >
        <form
          className="cph-form"
          noValidate
          onSubmit={(event) => {
            event.preventDefault();
            event.stopPropagation();
            handleSave();
          }}
        >
          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            <div className="space-y-4">
              <CphField {...title.props} label="Title" />
              <CphField {...authors.props} label="Authors" />
              <CphField {...pubYear.props} label="Publication Year" />
              <CphField {...journal.props} label="Journal" />
            </div>

            <div className="space-y-4">
              <CphField {...volume.props} label="Volume" />
              <CphField {...issue.props} label="Issue" />
              <CphField {...pages.props} label="Pages" />
              <CphField {...doi.props} label="DOI" />
            </div>
          </div>

          <div className="mt-6 pt-4 border-t border-cph-line flex justify-end space-x-3">
            <CphButton variant="secondary" onClick={requestClose}>
              Cancel
            </CphButton>
            <CphButton
              variant="primary"
              isDisabled={!isDirty}
              onClick={(event) => {
                event.preventDefault();
                handleSave();
              }}
            >
              Save Changes
            </CphButton>
          </div>
        </form>
      </CphDialog>

      <CphDialog
        isOpen={showUnsavedChanges}
        title="Unsaved Changes"
        description="You have unsaved changes. Do you want to discard them?"
      >
        <div className="flex justify-end space-x-3">
          <CphButton variant="text" onClick={() => setShowUnsavedChanges(false)}>
            Cancel
          </CphButton>
          <CphButton
            variant="destructive"
            onClick={() => {
              setShowUnsavedChanges(false);
              onClose();
            }}
          >
            Discard Changes
          </CphButton>
        </div>
      </CphDialog>
    </>
  );
}