import { useNavigate } from '@tanstack/react-router'
import { CphBadge, CphIcon, CphPanel } from '@nickrobison/colophon'
import type { LibraryItem } from '../../types/library'

export interface LibraryCardsProps {
  items: LibraryItem[]
  selectedIds: Set<string>
  onToggleSelect: (id: string) => void
  isLoading?: boolean
  emptyMessage?: string
}

/**
 * Card grid view of the library. Selection is controlled by the app; the card
 * header is the navigation target and the card checkbox stops propagation so
 * selecting a document never opens it.
 */
export function LibraryCards({
  items,
  selectedIds,
  onToggleSelect,
  isLoading = false,
  emptyMessage = 'No documents yet. Import a PDF to get started.',
}: LibraryCardsProps) {
  const navigate = useNavigate()

  if (isLoading) {
    return <p className="py-cph-10 text-center text-sm text-cph-ink-faint">Loading…</p>
  }

  if (items.length === 0) {
    return <p className="py-cph-10 text-center text-sm text-cph-ink-faint">{emptyMessage}</p>
  }

  return (
    <CphPanel heading="Library">
      <div data-testid="library-cards" className="grid gap-cph-4 sm:grid-cols-2 lg:grid-cols-3">
        {items.map((item) => (
          <article
            key={item.id}
            data-testid="library-card"
            data-selected={selectedIds.has(item.id) ? 'true' : undefined}
            onClick={() => navigate({ to: '/library/$documentId', params: { documentId: item.id } })}
            className={`cursor-pointer rounded-cph-sm border border-cph-line bg-cph-paper-raised p-cph-4 transition-shadow ${
              selectedIds.has(item.id)
                ? 'border-cph-ink shadow-cph-l1'
                : 'shadow-none hover:shadow-cph-l1'
            }`}
          >
            <div className="flex items-start gap-cph-3">
              <input
                type="checkbox"
                aria-label={`Select ${item.title}`}
                data-testid="card-select"
                checked={selectedIds.has(item.id)}
                onClick={(event) => event.stopPropagation()}
                onChange={() => onToggleSelect(item.id)}
                className="mt-1 h-4 w-4 shrink-0 rounded border-cph-line-dark"
              />
              <CphIcon name="book" size={20} aria-label={item.title} />
              <div className="min-w-0">
                <h3 className="truncate text-sm font-semibold text-cph-ink">{item.title}</h3>
                <p className="mt-cph-1 truncate text-sm text-cph-ink-soft">
                  {item.authors || 'Unknown author'}
                </p>
                <div className="mt-cph-2 flex items-center gap-cph-2 text-xs text-cph-ink-faint">
                  {item.publicationYear ? <span>{item.publicationYear}</span> : null}
                  <CphBadge tone={item.processingStatus === 'COMPLETED' ? 'sage' : 'neutral'}>
                    {item.processingStatus}
                  </CphBadge>
                </div>
              </div>
            </div>
          </article>
        ))}
      </div>
    </CphPanel>
  )
}