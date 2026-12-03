"use client";

import { useEffect, useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { notify } from '@nickrobison/colophon-notifications';
import { CphPanel, CphButton } from "@nickrobison/colophon";
import { CphTabs } from "@nickrobison/colophon-forms";
import { Upload, FolderOpen } from "lucide-react";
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

  const handleFileSelect = (event: React.ChangeEvent<HTMLInputElement>) => {
    if (event.target.files && event.target.files[0]) {
      setSelectedFile(event.target.files[0]);
    }
  };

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
    <div className="space-y-6">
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
                  <span className="flex items-center gap-2">
                    <Upload className="h-4 w-4" />
                    Single File Upload
                  </span>
                }
              >
                <p className="text-sm text-cph-ink-soft">
                  Upload a single PDF file from your computer. The file will be processed and added to the library.
                </p>
                <div className="space-y-4">
                  <div className="space-y-2">
                    <label htmlFor="file-upload">Select PDF file</label>
                    <input
                      id="file-upload"
                      type="file"
                      accept=".pdf"
                      onChange={handleFileSelect}
                      disabled={isUploading}
                    />
                    {selectedFile && (
                      <div className="text-sm text-cph-ink-soft">
                        Selected: {selectedFile.name} ({(selectedFile.size / 1024 / 1024).toFixed(2)} MB)
                      </div>
                    )}
                  </div>

                  <CphButton
                    onClick={handleWebUpload}
                    isDisabled={!selectedFile || isUploading}
                    className="w-full"
                  >
                    {isUploading ? "Uploading..." : "Upload and Process"}
                  </CphButton>

                  {uploadResult && (
                    <div className="p-3 bg-green-50 border border-green-200 rounded-md" aria-live="polite">
                      <div className="text-sm font-medium text-green-800">Upload Successful</div>
                      <div className="text-xs text-green-600 mt-1">
                        Import job: {uploadResult.importId} ({progress.status ?? uploadResult.status})
                      </div>
                      {progress.stage && (
                        <div className="text-xs text-green-700 mt-1">Stage: {progress.stage}</div>
                      )}
                      {progress.detail && (
                        <div className="text-xs text-green-700 mt-1">{progress.detail}</div>
                      )}
                      {progress.error && (
                        <div role="alert" className="text-xs text-red-700 mt-1">{progress.error}</div>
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
                  <span className="flex items-center gap-2">
                    <FolderOpen className="h-4 w-4" />
                    Bulk Directory Import
                  </span>
                }
              >
                <p className="text-sm text-cph-ink-soft">
                  Import multiple documents from a directory. This will process all PDF files in the selected directory.
                </p>
                <div className="space-y-4">
                  <div className="space-y-2">
                    <label htmlFor="directory-input">Directory path</label>
                    <div className="flex gap-2">
                      <input
                        id="directory-input"
                        placeholder="/path/to/documents"
                        disabled={true}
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

      <div className="flex justify-end gap-2">
        <CphButton variant="secondary" onClick={onClose} className="w-auto">
          Cancel
        </CphButton>
      </div>
    </div>
  );
}
