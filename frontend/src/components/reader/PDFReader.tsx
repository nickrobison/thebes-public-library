"use client";

import { useState } from "react";

import {
  CphPdfFullscreen,
  CphPdfRotate,
  CphPdfSearch,
  CphPdfStage,
  CphPdfToolGroup,
  CphPdfViewer,
  useCphPdfViewerPrefs,
  usePdfPageState,
  type CphPdfDocumentSource,
} from "@nickrobison/colophon-pdf";

import { ReaderToolbar } from "./ReaderToolbar";

interface PDFReaderProps {
  documentId: string;
  artifactId: string;
  downloadFilename?: string;
  /** Persisted zoom factor for this document/artifact, if any. */
  zoom?: number;
  /** Called with the new zoom factor after a user zoom change. */
  onZoomChange?: (zoom: number) => void;
}

const MIN_ZOOM = 0.25;
const MAX_ZOOM = 4;

/**
 * PDF reader backed by colophon-pdf (EmbedPDF).
 *
 * `CphPdfViewer` owns the document, page and zoom state. `ReaderChrome` reads
 * that state with colophon's hooks and feeds the app-owned toolbar, so every
 * control is wired to the live viewer instead of a local approximation.
 * Provider-scoped colophon controls (`CphPdfSearch`, `CphPdfToolGroup`) are
 * created inside the viewer and passed into the toolbar as children — colophon's
 * `usePdfPageState`/`useCphPdfViewerPrefs` throw outside a viewer.
 *
 * The colophon `CphPdfStage` exposes no fit-to-width/page API, so the fit
 * presets switch the stage layout (continuous vs single page) instead of
 * scaling the page.
 */
export function PDFReader({
  artifactId,
  downloadFilename,
  zoom,
  onZoomChange,
}: PDFReaderProps) {
  const source = `/api/v1/artifacts/${artifactId}/content` satisfies CphPdfDocumentSource;
  const filename = downloadFilename || `document-${artifactId}.pdf`;
  const [viewMode, setViewMode] = useState<"width" | "page">("width");

  return (
    <div className="flex h-full flex-col bg-cph-paper" data-testid="pdf-page-container">
      <CphPdfViewer
        source={source}
        minZoom={MIN_ZOOM}
        maxZoom={MAX_ZOOM}
        zoom={zoom}
        onZoomChange={onZoomChange}
      >
        <ReaderChrome
          viewMode={viewMode}
          onViewModeChange={setViewMode}
          downloadUrl={source}
          downloadFilename={filename}
        />
        <CphPdfStage
          layoutMode={viewMode === "width" ? "continuous" : "single"}
          style={{ flex: 1, minHeight: 0 }}
        />
      </CphPdfViewer>
    </div>
  );
}

interface ReaderChromeProps {
  viewMode: "width" | "page";
  onViewModeChange: (mode: "width" | "page") => void;
  downloadUrl: string;
  downloadFilename: string;
}

/**
 * Bridges the viewer's page/zoom state into the app-owned toolbar. Rendered as
 * a `CphPdfViewer` child, so the colophon contexts are always available.
 */
function ReaderChrome({
  viewMode,
  onViewModeChange,
  downloadUrl,
  downloadFilename,
}: ReaderChromeProps) {
  const { page, pageCount, goTo } = usePdfPageState();
  const { zoom, zoomIn, zoomOut, canZoomIn, canZoomOut } = useCphPdfViewerPrefs();

  return (
    <ReaderToolbar
      page={page}
      pageCount={pageCount}
      onPageChange={goTo}
      zoom={zoom}
      onZoomIn={zoomIn}
      onZoomOut={zoomOut}
      canZoomIn={canZoomIn}
      canZoomOut={canZoomOut}
      viewMode={viewMode}
      onViewModeChange={onViewModeChange}
      downloadUrl={downloadUrl}
      downloadFilename={downloadFilename}
    >
      <div data-testid="reader-search">
        <CphPdfSearch placeholder="Search..." />
      </div>
      <CphPdfToolGroup />
      {/* Colophon's controls take no testid props, so the wrappers carry
          the reader-* testids. */}
      <div data-testid="reader-rotate">
        <CphPdfRotate />
      </div>
      <div data-testid="reader-fullscreen">
        <CphPdfFullscreen />
      </div>
    </ReaderToolbar>
  );
}
