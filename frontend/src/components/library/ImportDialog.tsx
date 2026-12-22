"use client";

import { useEffect, useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { FolderOpen, Upload } from "lucide-react";
import { notify } from '@nickrobison/colophon-notifications';
import { CphPanel, CphButton, CphUploadZone } from "@nickrobison/colophon";
import { CphTabs } from "@nickrobison/colophon-forms";
import { useImportProgress } from "@/hooks/useImportProgress";

interface ImportDialogProps {
  onClose: () => void;
}

interface UploadResult {
  importId: string;
  status: string;
  originalFilename: string;
}

export function ImportDialog({ onClose }: ImportDialogProps) {
  const queryClient = useQueryClient();
  const [activeTab, setActiveTab] = useState("web-upload");
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [isUploading, setIsUploading] = useState(false);
  const [uploadResult, setUploadResult] = useState<UploadResult | null>(null);
  const progress = useImportProgress(uploadResult?.importId ?? null);

  useEffect(() => {
    if (progress.status === "COMPLETED") {
      void queryClient.invalidateQueries({ queryKey: ["library"] });
    }
  }, [progress.status, queryClient]);

  const handleWebUpload = async () => {
    if (!selectedFile) return;

    setIsUploading(true);
    try {
      const formData = new FormData();
      formData.append("file", selectedFile);

      const response = await fetch("/api/v1/upload", {
        method: "POST",
        body: formData,
      });

      if (!response.ok) {
        throw new Error("Upload failed");
      }

      const result = (await response.json()) as UploadResult;
      setUploadResult(result);
      setSelectedFile(null);
      notify.success(`Queued ${result.originalFilename} for import`);
      await queryClient.invalidateQueries({ queryKey: ["library"] });
    } catch (error) {
      console.error("Upload error:", error);
      notify.error("Upload failed. Please try again.");
    } finally {
      setIsUploading(false);
    }
  };

  return (
    <div className="space-y-cph-4">
      <CphTabs
        aria-label="Import type"
        value={activeTab}
        onChange={setActiveTab}
        tabs={[
          {
            id: "web-upload",
            label: "Web Upload",
            content: (
              <CphPanel
                heading={
                  <span className="flex items-center gap-cph-2">
                    <Upload size={16} aria-hidden />
                    Single File Upload
                  </span>
                }
              >
                <p className="text-sm text-cph-ink-soft">
                  Upload a single PDF file from your computer. The file will be processed and added to the library.
                </p>
                <div className="space-y-cph-3">
                  <CphUploadZone
                    label="Select PDF file"
                    accept={[".pdf"]}
                    isUploading={isUploading}
                    onSelect={(files) => setSelectedFile(files[0] ?? null)}
                  />

                  {selectedFile && (
                    <div className="text-sm text-cph-ink-soft">
                      Selected: {selectedFile.name} ({(selectedFile.size / 1024 / 1024).toFixed(2)} MB)
                    </div>
                  )}

                  <CphButton
                    onClick={handleWebUpload}
                    isDisabled={!selectedFile || isUploading}
                    className="w-full"
                  >
                    {isUploading ? "Uploading..." : "Upload and Process"}
                  </CphButton>

                  {uploadResult && (
                    <div className="rounded-cph-sm border border-cph-line bg-cph-paper-deep p-cph-3" aria-live="polite">
                      <div className="text-sm font-medium text-cph-ink">Upload Successful</div>
                      <div className="mt-cph-1 text-xs text-cph-ink-soft">
                        Import job: {uploadResult.importId} ({progress.status ?? uploadResult.status})
                      </div>
                      {progress.stage && (
                        <div className="mt-cph-1 text-xs text-cph-ink-soft">Stage: {progress.stage}</div>
                      )}
                      {progress.detail && (
                        <div className="mt-cph-1 text-xs text-cph-ink-soft">{progress.detail}</div>
                      )}
                      {progress.error && (
                        <div role="alert" className="mt-cph-1 text-xs text-cph-error">{progress.error}</div>
                      )}
                    </div>
                  )}
                </div>
              </CphPanel>
            ),
          },
          {
            id: "bulk-import",
            label: "Bulk Import",
            content: (
              <CphPanel
                heading={
                  <span className="flex items-center gap-cph-2">
                    <FolderOpen size={16} aria-hidden />
                    Bulk Directory Import
                  </span>
                }
              >
                <p className="text-sm text-cph-ink-soft">
                  Import multiple documents from a directory. This will process all PDF files in the selected directory.
                </p>
                <div className="space-y-cph-3">
                  <div className="space-y-cph-2">
                    <label htmlFor="directory-input">Directory path</label>
                    <div className="flex gap-cph-2">
                      <input
                        id="directory-input"
                        placeholder="/path/to/documents"
                        disabled={true}
                        className="flex-1 rounded-cph-sm border border-cph-line bg-cph-paper-raised px-cph-2 py-cph-1 text-sm text-cph-ink"
                      />
                      <CphButton variant="secondary" isDisabled className="w-auto">
                        Browse
                      </CphButton>
                    </div>
                    <div className="text-sm text-cph-ink-soft">
                      Note: Bulk import directory functionality is planned for Phase 4.
                    </div>
                  </div>

                  <CphButton isDisabled className="w-full">
                    Start Bulk Import
                  </CphButton>
                </div>
              </CphPanel>
            ),
          },
        ]}
      />

      <div className="flex justify-end gap-cph-2">
        <CphButton variant="secondary" onClick={onClose} className="w-auto">
          Cancel
        </CphButton>
      </div>
    </div>
  );
}