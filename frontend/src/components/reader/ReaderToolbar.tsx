"use client";

import type { KeyboardEvent, ReactNode } from "react";

export interface ReaderToolbarProps {
  /** Current page (1-based), from the viewer's page state. */
  page: number;
  /** Total pages; `0` until the document is ready. */
  pageCount: number;
  onPageChange: (page: number) => void;
  /** Zoom factor (1 = 100%), from the viewer's prefs. */
  zoom: number;
  onZoomIn: () => void;
  onZoomOut: () => void;
  canZoomIn: boolean;
  canZoomOut: boolean;
  viewMode: "width" | "page";
  onViewModeChange: (mode: "width" | "page") => void;
  downloadUrl: string;
  downloadFilename: string;
  /**
   * Viewer-scoped colophon controls (search, tool group). They read state from
   * the `CphPdfViewer` context, so the owner renders them inside the viewer and
   * passes them through here to keep one toolbar row.
   */
  children?: ReactNode;
}

/**
 * Reader toolbar.
 *
 * Pure presentational chrome: page/zoom state and navigation come in as props
 * from `ReaderChrome` (in `PDFReader.tsx`), which reads the colophon-pdf viewer
 * context. That split keeps this component renderable in tests without an
 * EmbedPDF engine while the provider-scoped controls (`children`) stay inside
 * the real viewer.
 *
 * Fit presets: colophon-pdf exposes no fit-to-width/page API, so the buttons
 * switch the stage layout (`continuous` / `single`) rather than scaling the
 * page.
 *
 * Rotate/fullscreen come from colophon's `CphPdfRotate` / `CphPdfFullscreen`,
 * rendered inside the viewer as provider-scoped children.
 */

function handlePageInputChange(
  value: string,
  pageCount: number,
  onPageChange: (page: number) => void,
) {
  if (value === "") return;
  const page = parseInt(value, 10);
  if (!Number.isNaN(page) && page >= 1 && (pageCount === 0 || page <= pageCount)) {
    onPageChange(page);
  }
}

function handlePageInputKeyDown(
  e: KeyboardEvent<HTMLInputElement>,
  pageCount: number,
  onPageChange: (page: number) => void,
) {
  if (e.key === "Enter") {
    handlePageInputChange(e.currentTarget.value, pageCount, onPageChange);
    e.currentTarget.blur();
  }
}

/** App-owned fit-mode preset (colophon-pdf has no preset control yet). */
function FitButton({
  testId,
  ariaLabel,
  active,
  onSelect,
  title,
  children,
}: {
  testId: string;
  ariaLabel: string;
  active: boolean;
  onSelect: () => void;
  title: string;
  children: ReactNode;
}) {
  return (
    <button
      data-testid={testId}
      aria-label={ariaLabel}
      aria-pressed={active}
      onClick={onSelect}
      className={`rounded p-1.5 transition-colors ${
        active
          ? "bg-cph-accent-soft text-cph-accent-dark"
          : "hover:bg-cph-paper-deep"
      }`}
      title={title}
    >
      {children}
    </button>
  );
}

function ToolIcon({ path }: { path: string }) {
  return (
    <svg className="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
      <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d={path} />
    </svg>
  );
}

export function ReaderToolbar({
  page,
  pageCount,
  onPageChange,
  zoom,
  onZoomIn,
  onZoomOut,
  canZoomIn,
  canZoomOut,
  viewMode,
  onViewModeChange,
  downloadUrl,
  downloadFilename,
  children,
}: ReaderToolbarProps) {
  const zoomPercent = Math.round(zoom * 100);

  return (
    <div
      className="flex flex-wrap items-center gap-2 border-b border-cph-line bg-cph-paper-raised p-2"
      role="toolbar"
      aria-label="PDF reader controls"
    >
      {/* Navigation: app-owned controls driven by the viewer's page state. */}
      <div className="flex items-center gap-1 border-r border-cph-line pr-2">
        <button
          data-testid="reader-prev"
          aria-label="Previous page"
          onClick={() => onPageChange(page - 1)}
          disabled={page <= 1}
          className="rounded p-1.5 transition-colors hover:bg-cph-paper-deep disabled:cursor-not-allowed disabled:opacity-50"
          title="Previous page"
        >
          <ToolIcon path="M15 19l-7-7 7-7" />
        </button>
        <button
          data-testid="reader-next"
          aria-label="Next page"
          onClick={() => onPageChange(page + 1)}
          disabled={pageCount > 0 && page >= pageCount}
          className="rounded p-1.5 transition-colors hover:bg-cph-paper-deep disabled:cursor-not-allowed disabled:opacity-50"
          title="Next page"
        >
          <ToolIcon path="M9 5l7 7-7 7" />
        </button>
        <div className="flex items-center gap-1">
          <input
            data-testid="reader-page-input"
            aria-label="Page number"
            type="number"
            min="1"
            max={pageCount > 0 ? pageCount : undefined}
            value={page}
            onChange={(e) => handlePageInputChange(e.target.value, pageCount, onPageChange)}
            onKeyDown={(e) => handlePageInputKeyDown(e, pageCount, onPageChange)}
            className="w-16 rounded border border-cph-line bg-cph-paper px-1 py-0.5 text-center text-sm text-cph-ink"
          />
          <span data-testid="reader-page-total" aria-hidden="true" className="text-sm text-cph-ink-soft">
            of {pageCount > 0 ? pageCount : "?"}
          </span>
        </div>
      </div>

      {/* Zoom: app-owned controls driven by the viewer's stage zoom. */}
      <div className="flex items-center gap-1 border-r border-cph-line pr-2">
        <button
          data-testid="reader-zoom-out"
          aria-label="Zoom out"
          onClick={onZoomOut}
          disabled={!canZoomOut}
          className="rounded p-1.5 transition-colors hover:bg-cph-paper-deep disabled:cursor-not-allowed disabled:opacity-50"
          title="Zoom out"
        >
          <ToolIcon path="M21 12H3" />
        </button>
        <span
          data-testid="reader-zoom-level"
          aria-label={`Current zoom: ${zoomPercent}%`}
          className="w-16 text-center font-mono text-sm text-cph-ink"
        >
          {zoomPercent}%
        </span>
        <button
          data-testid="reader-zoom-in"
          aria-label="Zoom in"
          onClick={onZoomIn}
          disabled={!canZoomIn}
          className="rounded p-1.5 transition-colors hover:bg-cph-paper-deep disabled:cursor-not-allowed disabled:opacity-50"
          title="Zoom in"
        >
          <ToolIcon path="M12 4v16m8-8H4" />
        </button>
      </div>

      {/* Fit modes: app-owned presets; switch the stage layout. */}
      <div className="flex items-center gap-1 border-r border-cph-line pr-2">
        <FitButton
          testId="reader-fit-width"
          ariaLabel="Fit width"
          active={viewMode === "width"}
          onSelect={() => onViewModeChange("width")}
          title="Continuous scroll (fit width)"
        >
          <ToolIcon path="M4 8V4m0 0h4M4 4l5 5m11-1V4m0 0h-4m4 0l-5 5M4 16v4m0 0h4m-4 0l5-5m11 5l-5-5m5 5v-4m0 4h-4" />
        </FitButton>
        <FitButton
          testId="reader-fit-page"
          ariaLabel="Fit page"
          active={viewMode === "page"}
          onSelect={() => onViewModeChange("page")}
          title="One page at a time (fit page)"
        >
          <ToolIcon path="M9 12h6m-6 4h6m2 5H7a2 2 0 01-2-2V5a2 2 0 012-2h5.586a1 1 0 01.707.293l5.414 5.414a1 1 0 01.293.707V19a2 2 0 01-2 2z" />
        </FitButton>
      </div>

      {/* Viewer-scoped colophon controls (search + tool switcher). */}
      {children ? (
        <div className="flex items-center gap-1 border-r border-cph-line pr-2">{children}</div>
      ) : null}

      {/* Download stays app-side: it needs the artifact source URL. */}
      <div className="flex items-center gap-1">
        <a
          data-testid="reader-download"
          aria-label="Download"
          href={downloadUrl}
          download={downloadFilename}
          className="rounded p-1.5 transition-colors hover:bg-cph-paper-deep"
          title="Download"
        >
          <ToolIcon path="M4 16v1a3 3 0 003 3h10a3 3 0 003-3v-1m-4-4l-4 4m0 0l-4-4m4 4V4" />
        </a>
      </div>
    </div>
  );
}

export { handlePageInputChange, handlePageInputKeyDown };
