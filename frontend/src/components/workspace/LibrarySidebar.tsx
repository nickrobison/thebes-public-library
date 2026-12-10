import { CphButton, CphIcon, CphNavSection } from '@nickrobison/colophon'
import { Link } from '@tanstack/react-router'
import type { LibraryItem } from '../../types/library'

export interface LibrarySidebarProps {
  items: LibraryItem[]
  activeDocumentId?: string
  collapsed: boolean
  onCollapsedChange: (collapsed: boolean) => void
  isLoading?: boolean
}

/**
 * Sidebar listing the library's documents. Renders as a nav list when expanded
 * and a single expand control when collapsed. The list is a hand-rolled list of
 * router links so links keep their own navigation semantics and the document
 * testids stay stable; `CphNavMenu` owns selection for non-link nav, and
 * `CphNavSection` owns the collapsible group.
 */
export function LibrarySidebar({
  items,
  activeDocumentId,
  collapsed,
  onCollapsedChange,
  isLoading = false,
}: LibrarySidebarProps) {
  if (collapsed) {
    return (
      <div className="flex h-full flex-col border-r border-cph-line bg-cph-paper">
        <div className="p-2">
          <CphButton
            variant="text"
            aria-label="Expand library sidebar"
            data-testid="sidebar-expand"
            onClick={() => onCollapsedChange(false)}
          >
            <CphIcon name="chevron" aria-label="Expand library sidebar" />
          </CphButton>
        </div>
      </div>
    )
  }

  return (
    <div
      className="flex h-full flex-col border-r border-cph-line bg-cph-paper"
      data-testid="library-sidebar"
    >
      <div className="flex items-center justify-between border-b border-cph-line px-3 py-2">
        <h2 className="text-sm font-semibold text-cph-ink">Library</h2>
        <CphButton
          variant="text"
          aria-label="Collapse library sidebar"
          data-testid="sidebar-collapse"
          onClick={() => onCollapsedChange(true)}
        >
          <CphIcon name="chevron" aria-label="Collapse library sidebar" />
        </CphButton>
      </div>

      <CphNavSection title="Documents" defaultExpanded>
        <ul className="flex-1 overflow-y-auto p-2">
          {isLoading ? (
            <li className="px-2 py-4 text-sm text-cph-ink-soft">Loading…</li>
          ) : items.length === 0 ? (
            <li className="px-2 py-4 text-sm text-cph-ink-soft">No documents yet.</li>
          ) : (
            items.map((item) => {
              const isActive = item.id === activeDocumentId
              return (
                <li key={item.id}>
                  <Link
                    to="/library/$documentId"
                    params={{ documentId: item.id }}
                    data-testid="sidebar-document-link"
                    aria-current={isActive ? 'page' : undefined}
                    className={`block rounded px-2 py-2 text-sm transition-colors ${
                      isActive
                        ? 'bg-cph-ink font-medium text-cph-paper'
                        : 'text-cph-ink hover:bg-cph-line'
                    }`}
                  >
                    <span className="block truncate font-medium">{item.title}</span>
                    <span
                      className={`block truncate text-xs ${
                        isActive ? 'text-cph-paper' : 'text-cph-ink-soft'
                      }`}
                    >
                      {item.authors || 'Unknown author'}
                      {item.publicationYear ? ` · ${item.publicationYear}` : ''}
                    </span>
                  </Link>
                </li>
              )
            })
          )}
        </ul>
      </CphNavSection>
    </div>
  )
}