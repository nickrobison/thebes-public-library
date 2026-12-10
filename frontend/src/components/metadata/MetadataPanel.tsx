"use client";

import { useEffect, useState } from 'react';
import { notify } from '@nickrobison/colophon-notifications';
import { useDocumentMetadata } from '../../hooks/useDocumentMetadata';
import { useUnsavedChanges } from '../../hooks/useUnsavedChanges';
import { MetadataEditorModal, type BibliographicFields } from './MetadataEditorModal';
import { CphButton, CphDialog } from '@nickrobison/colophon';
import { CphField, CphSaveIndicator, useCphField, useCphForm } from '@nickrobison/colophon-forms';
import { useFormIsDirty } from './useFormIsDirty';

interface MetadataPanelProps {
  documentId: string;
}

export function MetadataPanel({ documentId }: MetadataPanelProps) {
  const { data: document, isLoading, error, mutate } = useDocumentMetadata(documentId);

  // Side effects belong in an effect, not in a render branch (StrictMode would
  // double-toast from render).
  useEffect(() => {
    if (error) {
      notify.error('Failed to load metadata');
    }
  }, [error]);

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
        <div className="text-cph-error">Error loading metadata</div>
      </div>
    );
  }

  if (!document) {
    return (
      <div className="rounded-lg border border-cph-line bg-cph-paper-raised p-6">
        <div className="text-cph-ink-soft">No metadata available</div>
      </div>
    );
  }

  return (
    // Keyed by document so switching documents remounts the form with the new
    // defaults instead of showing the previous document's values.
    <MetadataPanelInner
      key={documentId}
      document={document as BibliographicFields}
      mutate={mutate}
    />
  );
}

interface MetadataPanelInnerProps {
  document: BibliographicFields;
  mutate: (data: Partial<BibliographicFields>) => Promise<void>;
}

function MetadataPanelInner({ document, mutate }: MetadataPanelInnerProps) {
  const [isModalOpen, setIsModalOpen] = useState(false);
  const [saveState, setSaveState] = useState<'idle' | 'saving' | 'saved' | 'error'>('idle');

  const { form } = useCphForm<BibliographicFields>({
    defaultValues: document,
    onSubmit: async (values) => {
      setSaveState('saving');
      try {
        await mutate(values);
        // Only clear the dirty flag once the server accepted the save; on
        // failure the edits stay dirty so the user can retry.
        form.reset(values);
        setSaveState('saved');
      } catch {
        // The mutation hook owns the error notify.
        setSaveState('error');
      }
    },
    explicitSave: true,
  });

  const isDirty = useFormIsDirty(form);

  // A save invalidates the query and refetches the document; sync the form to
  // the new server values once the user has no pending edits. While the form is
  // dirty, keep their work (a background refetch must not clobber it).
  useEffect(() => {
    if (!isDirty) {
      form.reset(document);
    }
  }, [document, isDirty]);

  const { showWarning, setShowWarning, confirmDiscard, cancelDiscard } = useUnsavedChanges(
    isDirty,
    {},
  );

  const title = useCphField(form, 'title');
  const authors = useCphField(form, 'authors');
  const pubYear = useCphField(form, 'pubYear');
  const journal = useCphField(form, 'journal');
  const volume = useCphField(form, 'volume');
  const issue = useCphField(form, 'issue');
  const pages = useCphField(form, 'pages');
  const doi = useCphField(form, 'doi');

  const handleModalSave = async (updated: BibliographicFields) => {
    try {
      await mutate(updated);
    } catch {
      // Keep the dialog open so the user can retry; the hook toasts the error.
      return;
    }
    setIsModalOpen(false);
  };

  return (
    <div data-testid="metadata-panel" className="rounded-lg border border-cph-line bg-cph-paper-raised p-6">
      <div className="mb-6 flex items-center justify-between">
        <h2 className="text-xl font-semibold text-cph-ink">Bibliographic Metadata</h2>
        <CphButton variant="primary" onClick={() => setIsModalOpen(true)}>
          Edit All
        </CphButton>
      </div>

      <form
        className="cph-form"
        noValidate
        onSubmit={(event) => {
          event.preventDefault();
          event.stopPropagation();
          void form.handleSubmit();
        }}
      >
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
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

        <div className="mt-6 flex flex-wrap items-center justify-between gap-3 border-t border-cph-line pt-4">
          <div className="flex items-center gap-3">
            <CphSaveIndicator state={saveState} />
            <span className="text-sm text-cph-ink-soft">Version: {document.version}</span>
          </div>
          <div className="flex items-center gap-3">
            {isDirty && <span className="text-sm text-cph-accent-dark">Unsaved changes</span>}
            <CphButton variant="secondary" isDisabled={!isDirty} onClick={() => form.reset()}>
              Reset
            </CphButton>
            <CphButton
              variant="primary"
              isDisabled={!isDirty}
              onClick={(event) => {
                event.preventDefault();
                void form.handleSubmit();
              }}
            >
              Save Changes
            </CphButton>
          </div>
        </div>
      </form>

      {isModalOpen && (
        <MetadataEditorModal
          isOpen={isModalOpen}
          onClose={() => setIsModalOpen(false)}
          initialData={document}
          onSave={handleModalSave}
        />
      )}

      <CphDialog
        isOpen={showWarning}
        title="Unsaved Changes"
        description="You have unsaved changes. Do you want to discard them?"
      >
        <div className="flex justify-end space-x-3">
          <CphButton variant="text" onClick={cancelDiscard}>
            Cancel
          </CphButton>
          <CphButton
            variant="destructive"
            onClick={() => {
              confirmDiscard();
              form.reset();
            }}
          >
            Discard Changes
          </CphButton>
        </div>
      </CphDialog>
    </div>
  );
}
