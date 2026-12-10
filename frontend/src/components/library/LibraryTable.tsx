import { useNavigate } from '@tanstack/react-router'
import { CphStatusChip } from '@nickrobison/colophon-table'
import type { LibraryItem, SortField } from '../../types/library'

/** Column descriptors; ids are the sort keys and the URL `sortField` values. */
const COLUMNS: Array<{ id: SortField; header: string }> = [
  { id: 'title', header: 'Title' },
  { id: 'authors', header: 'Authors' },
  { id: 'publicationYear', header: 'Publication Year' },
  { id: 'processingStatus', header: 'Processing Status' },
]

export interface LibraryTableProps {
  items: LibraryItem[]
  sortField: SortField
  sortDir: 'asc' | 'desc'
  onSortChange: (field: SortField, dir: 'asc' | 'desc') => void
  selectedIds: Set<string>
  onToggleSelect: (id: string) => void
  onToggleSelectAll: () => void
  isLoading?: boolean
  emptyMessage?: string
}

export function LibraryTable({
  items,
  sortField,
  sortDir,
  onSortChange,
  selectedIds,
  onToggleSelect,
  onToggleSelectAll,
  isLoading = false,
  emptyMessage = 'No documents yet. Import a PDF to get started.',
}: LibraryTableProps) {
  const navigate = useNavigate()

  const allSelected = items.length > 0 && items.every((item) => selectedIds.has(item.id))

  return (
    <table
      data-testid="library-table"
      className="cph-table w-full overflow-hidden rounded-md border border-cph-line bg-cph-paper"
    >
      <colgroup>
        <col className="cph-table__col-select" />
        {COLUMNS.map((column) => (
          <col key={column.id} />
        ))}
      </colgroup>
      <thead>
        <tr>
          <th className="w-10">
            <input
              type="checkbox"
              aria-label="Select all documents"
              data-testid="select-all"
              checked={allSelected}
              onChange={onToggleSelectAll}
              className="h-4 w-4 rounded border-cph-line"
            />
          </th>
          {COLUMNS.map((column) => {
            const isActive = column.id === sortField
            return (
              <th key={column.id} className="cph-table__header-cell text-left">
                <button
                  type="button"
                  data-testid={`sort-${column.id}`}
                  aria-label={`Sort by ${column.header}`}
                  aria-sort={
                    isActive ? (sortDir === 'asc' ? 'ascending' : 'descending') : undefined
                  }
                  className="inline-flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-cph-ink-soft hover:text-cph-ink"
                  onClick={() => {
                    const direction: 'asc' | 'desc' =
                      isActive && sortDir === 'asc' ? 'desc' : 'asc'
                    onSortChange(column.id, direction)
                  }}
                >
                  {column.header}
                  <SortIndicator active={isActive} dir={sortDir} />
                </button>
              </th>
            )
          })}
        </tr>
      </thead>
      <tbody>
        {isLoading ? (
          <tr>
            <td colSpan={COLUMNS.length + 1} className="cph-table__empty">
              Loading…
            </td>
          </tr>
        ) : items.length === 0 ? (
          <tr>
            <td colSpan={COLUMNS.length + 1} className="cph-table__empty">
              {emptyMessage}
            </td>
          </tr>
        ) : (
          items.map((item) => {
            const isSelected = selectedIds.has(item.id)
            return (
              <tr
                key={item.id}
                data-testid="library-row"
                data-state={isSelected ? 'selected' : undefined}
                onClick={() =>
                  navigate({ to: '/library/$documentId', params: { documentId: item.id } })
                }
                className="cph-table__row cursor-pointer hover:bg-cph-paper-deep"
              >
                <td onClick={(event) => event.stopPropagation()}>
                  <input
                    type="checkbox"
                    aria-label={`Select ${item.title}`}
                    data-testid="row-select"
                    checked={isSelected}
                    onChange={() => onToggleSelect(item.id)}
                    className="h-4 w-4 rounded border-cph-line"
                  />
                </td>
                <td data-testid="cell-title" className="font-medium text-cph-ink">
                  {item.title}
                </td>
                <td className="text-cph-ink-soft">{item.authors || '—'}</td>
                <td className="text-cph-ink-soft">{item.publicationYear ?? '—'}</td>
                <td className="cph-table__cell">
                  <StatusChip status={item.processingStatus} />
                </td>
              </tr>
            )
          })
        )}
      </tbody>
    </table>
  )
}

function StatusChip({ status }: { status: string }) {
  return <CphStatusChip tone={statusTone(status)}>{status}</CphStatusChip>
}

function statusTone(status: string): 'neutral' | 'sage' | 'orange' | 'error' {
  switch (status.toUpperCase()) {
    case 'COMPLETED':
    case 'AVAILABLE':
      return 'sage'
    case 'PENDING':
    case 'PROCESSING':
      return 'orange'
    case 'FAILED':
    case 'ERROR':
      return 'error'
    default:
      return 'neutral'
  }
}

function SortIndicator({ active, dir }: { active: boolean; dir: 'asc' | 'desc' }) {
  // `.cph-table__sort-arrow` has no generated glyph, so render one for both
  // states: a muted up/down affordance when inactive, the real arrow when
  // active.
  return (
    <span
      aria-hidden="true"
      className={active ? 'cph-table__sort-arrow' : 'cph-table__sort-arrow opacity-40'}
      data-direction={active ? dir : undefined}
    >
      {active ? (dir === 'asc' ? '▲' : '▼') : '↕'}
    </span>
  )
}
