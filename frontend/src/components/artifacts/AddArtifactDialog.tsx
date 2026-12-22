"use client";

import { useEffect, useState } from 'react';
import { notify } from '@nickrobison/colophon-notifications';
import { useQueryClient } from '@tanstack/react-query';
import { CphButton, CphDialog, CphMeter, CphProcessingBadge, CphUploadZone } from '@nickrobison/colophon';
import { useImportPolling } from '../../hooks/useArtifacts';

interface AddArtifactDialogProps {
  isOpen: boolean;
  onClose: () => void;
  onUpload: (file: File) => Promise<{ jobId: string }>;
  documentId: string;
}

export function AddArtifactDialog({ isOpen, onClose, onUpload, documentId }: AddArtifactDialogProps) {
  const queryClient = useQueryClient();
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [isUploading, setIsUploading] = useState(false);
  const [uploadId, setUploadId] = useState<string | null>(null);
  const [progress, setProgress] = useState<number>(0);

  // The dialog component stays mounted across open/close (only CphDialog's
  // children unmount), so reset the upload session whenever it closes. The
  // COMPLETED path calls onClose() directly, which would otherwise leave the
  // previous job's status on screen when reopened.
  useEffect(() => {
    if (!isOpen) {
      setSelectedFile(null);
      setUploadId(null);
      setProgress(0);
      setIsUploading(false);
    }
  }, [isOpen]);

  const { data: importStatus } = useImportPolling(uploadId || '', (status) => {
    if (status.status === 'COMPLETED') {
      setIsUploading(false);
      setProgress(100);
      notify.success('Artifact uploaded successfully');
      // Refresh the artifacts list so the new file shows up; the panel's
      // artifacts query owns this data.
      void queryClient.invalidateQueries({ queryKey: ['artifacts', documentId] });
      onClose();
    } else if (status.status === 'FAILED') {
      setIsUploading(false);
      notify.error(`Upload failed: ${status.error || 'Unknown error'}`);
    }
  });

  const handleFileSelect = (files: File[]) => {
    const file = files[0];
    if (file) {
      setSelectedFile(file);
    }
  };

  const handleUpload = async () => {
    if (!selectedFile) {
      notify.error('Please select a file');
      return;
    }

    setIsUploading(true);
    setProgress(0);
    try {
      const result = await onUpload(selectedFile);
      setUploadId(result.jobId);
    } catch (error) {
      notify.error(error instanceof Error ? error.message : 'Failed to start upload');
      setIsUploading(false);
    }
  };

  const handleClose = () => {
    if (!isUploading) {
      onClose();
      setSelectedFile(null);
      setUploadId(null);
      setProgress(0);
    }
  };

  return (
    <CphDialog
      isOpen={isOpen}
      onOpenChange={(open) => {
        if (!open) handleClose();
      }}
      title="Upload Artifact"
    >
      <div className="space-y-4">
        <CphUploadZone
          label="Select File"
          accept={['.pdf']}
          hints={["Drop a PDF here or click Select File."]}
          isUploading={isUploading}
          progress={progress}
          onSelect={handleFileSelect}
        />
        {selectedFile && !isUploading && (
          <div className="text-sm text-cph-ink-soft">
            Selected: {selectedFile.name} ({(selectedFile.size / 1024).toFixed(1)} KB)
          </div>
        )}

        {importStatus && (
          <div className="space-y-2">
            <div className="text-sm font-medium text-cph-ink">Upload Status:</div>
            <div className="flex items-center gap-2">
              <CphMeter
                value={importStatus.processingProgress ?? 0}
                max={100}
                compact
                ariaLabel="Upload progress"
              />
              <span className="text-xs text-cph-ink-soft">
                {importStatus.processingProgress ?? 0}%
              </span>
            </div>
            <CphProcessingBadge
              status={importStatus.status === 'COMPLETED' ? 'available' : importStatus.status === 'FAILED' ? 'failed' : 'pending'}
              label={importStatus.status}
              message={importStatus.status === 'FAILED' ? importStatus.error : undefined}
            />
            {importStatus.error && (
              <div className="text-xs text-cph-error">
                Error: {importStatus.error}
              </div>
            )}
          </div>
        )}
      </div>

      <div className="flex justify-end gap-3 mt-6">
        <CphButton variant="secondary" onClick={handleClose} isDisabled={isUploading}>
          Cancel
        </CphButton>
        <CphButton
          onClick={handleUpload}
          isDisabled={!selectedFile || isUploading}
        >
          {isUploading ? 'Uploading...' : 'Upload'}
        </CphButton>
      </div>
    </CphDialog>
  );
}