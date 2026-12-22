import { useMemo } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useParams } from '@tanstack/react-router'
import { getDocument } from '../api/documents'
import { useLibrary } from '../hooks/useLibrary'
import { usePreferences } from '../hooks/usePreferences'
import { CphSplitPane } from '@nickrobison/colophon'
import { LibrarySidebar } from '../components/workspace/LibrarySidebar'
import { PDFReader } from '../components/reader/PDFReader'
import { MetadataPanel } from '../components/metadata/MetadataPanel'
import { ProcessingPanel } from '../components/processing/ProcessingPanel'
import { ArtifactsPanel } from '../components/artifacts/ArtifactsPanel'
import { DocumentActions } from '../components/workspace/DocumentActions'

const DEFAULT_LEFT_PERCENT = 28

/** Scrolls a side panel into view; used by the document actions menu. */
function revealPanel(testId: string) {
  document.querySelector(`[data-testid="${testId}"]`)?.scrollIntoView({
    behavior: 'smooth',
    block: 'start',
  });
}

export default function LibraryDocumentRoute() {
  const { documentId } = useParams({ from: '/library/$documentId' })
  const { preferences, updatePreferences } = usePreferences()
  const library = useLibrary({ limit: 100 })

  const document = useQuery({
    queryKey: ['document', documentId],
    queryFn: () => getDocument(documentId),
  })

  const leftPercent = preferences.splitPaneSizes[0] ?? DEFAULT_LEFT_PERCENT
  const sidebarCollapsed = preferences.panelCollapsedStates.sidebar ?? false

  const preferredArtifact = useMemo(() => {
    const doc = document.data
    if (!doc) return null
    return doc.artifacts.find((artifact) => artifact.isPreferred) ?? doc.artifacts[0] ?? null
  }, [document.data])

  const readerZoomKey = preferredArtifact ? `${documentId}:${preferredArtifact.id}` : null
  const readerZoom = readerZoomKey ? preferences.readerZoom[readerZoomKey] : undefined

  const sidebar = (
    <LibrarySidebar
      items={library.data?.items ?? []}
      activeDocumentId={documentId}
      collapsed={sidebarCollapsed}
      onCollapsedChange={(collapsed) =>
        updatePreferences({ panelCollapsedStates: { ...preferences.panelCollapsedStates, sidebar: collapsed } })
      }
      isLoading={library.isLoading}
    />
  )

  if (document.isLoading) {
    return <div className="p-6 text-sm text-cph-ink-soft">Loading document…</div>
  }

  if (document.isError) {
    return (
      <div className="p-6">
        <p className="text-sm text-cph-error">Failed to load document: {document.error.message}</p>
      </div>
    )
  }

  const doc = document.data
  if (!doc) {
    return <div className="p-6 text-sm text-cph-ink-soft">Document not found.</div>
  }

  const reader = preferredArtifact ? (
    <PDFReader
      documentId={documentId}
      artifactId={preferredArtifact.id}
      downloadFilename={preferredArtifact.originalFilename ?? 'document.pdf'}
      zoom={readerZoom}
      onZoomChange={(zoom) => {
        if (readerZoomKey) {
          updatePreferences({
            readerZoom: { ...preferences.readerZoom, [readerZoomKey]: zoom },
          })
        }
      }}
    />
  ) : (
    <div className="flex h-full items-center justify-center p-6 text-sm text-cph-ink-soft">
      This document has no artifacts yet.
    </div>
  )

  return (
    <div className="tpl-workspace flex flex-col" data-testid="document-workspace">
      <div className="flex items-center justify-between border-b border-cph-line bg-cph-paper-raised px-4 py-2">
        <h1 className="truncate text-base font-semibold" data-testid="document-title">
          {doc.title}
        </h1>
        <DocumentActions
          onEditMetadata={() => revealPanel('metadata-panel')}
          onViewProcessingHistory={() => revealPanel('processing-panel')}
          onAddArtifact={() => revealPanel('artifacts-panel')}
        />
      </div>

      <div className="min-h-0 flex-1">
        <CphSplitPane
          primary={sidebar}
          secondary={
            <div className="flex h-full min-w-0">
              <section className="min-w-0 flex-1 border-r border-cph-line bg-cph-paper-deep">
                {reader}
              </section>
              <aside
                data-testid="document-sidepanels"
                className="w-[380px] shrink-0 space-y-4 overflow-y-auto bg-cph-paper p-4"
              >
                <MetadataPanel documentId={documentId} />
                <ArtifactsPanel documentId={documentId} />
                <ProcessingPanel documentId={documentId} />
              </aside>
            </div>
          }
          primaryPercent={leftPercent}
          onPrimaryPercentChange={(percent) =>
            updatePreferences({ splitPaneSizes: [percent, 100 - percent] })
          }
          minPrimaryPercent={15}
          maxPrimaryPercent={70}
          aria-label="Resize library sidebar"
        />
      </div>
    </div>
  )
}
