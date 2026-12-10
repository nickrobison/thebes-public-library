import { useCallback, useLayoutEffect, useRef, useState } from 'react'
import { useNavigate, useSearch } from '@tanstack/react-router'
import { FileUp } from 'lucide-react'
import { CphButton, CphDialog, CphToggleButtonGroup } from '@nickrobison/colophon'
import { CphSelect } from '@nickrobison/colophon-forms'
import { LibraryTable } from '../components/library/LibraryTable'
import { LibraryCards } from '../components/library/LibraryCards'
import { SelectionToolbar } from '../components/library/SelectionToolbar'
import { ImportDialog } from '../components/library/ImportDialog'
import { useLibrary } from '../hooks/useLibrary'
import type { SortField } from '../types/library'

export const SORT_FIELDS: Array<{ value: SortField; label: string }> = [
  { value: 'title', label: 'Title' },
  { value: 'authors', label: 'Authors' },
  { value: 'publicationYear', label: 'Publication Year' },
  { value: 'processingStatus', label: 'Processing Status' },
  { value: 'createdAt', label: 'Date Added' },
]

export const SORT_FIELD_VALUES: SortField[] = [
  'title',
  'authors',
  'publicationYear',
  'processingStatus',
  'createdAt',
]

export interface LibrarySearch {
  view: 'table' | 'card'
  sortField: SortField
  sortDir: 'asc' | 'desc'
}

export function validateLibrarySearch(search: Record<string, unknown>): LibrarySearch {
  const view = search.view === 'card' ? 'card' : 'table'
  const requested = search.sortField as SortField
  const sortField = SORT_FIELD_VALUES.includes(requested) ? requested : 'title'
  const sortDir = search.sortDir === 'desc' ? 'desc' : 'asc'
  return { view, sortField, sortDir }
}

/**
 * Table/Card view toggle built on the colophon `CphToggleButtonGroup`
 * (single-select group semantics). The group does not forward arbitrary
 * attributes to its toggle buttons, so the legacy `view-table`/`view-card`
 * testids the e2e suite addresses them by are stamped onto the rendered
 * buttons once mounted.
 *
 * TODO(colophon #222): CphToggleButtonGroup should forward `data-*` attributes
 * (or a per-option test id) to its options. Drop this DOM stamping once it
 * does.
 */
function ViewToggle({
  value,
  onChange,
}: {
  value: 'table' | 'card'
  onChange: (view: 'table' | 'card') => void
}) {
  const groupRef = useRef<HTMLDivElement>(null)

  useLayoutEffect(() => {
    const radios = groupRef.current?.querySelectorAll<HTMLElement>('[role="radio"]')
    radios?.[0]?.setAttribute('data-testid', 'view-table')
    radios?.[1]?.setAttribute('data-testid', 'view-card')
  }, [value])

  const optionClassName =
    'rounded px-2 py-1 text-sm text-cph-ink-soft data-[selected]:bg-cph-accent-soft data-[selected]:text-cph-accent-dark'

  return (
    <div ref={groupRef}>
      <CphToggleButtonGroup
        label="Library view"
        value={value}
        onChange={onChange}
        options={[
          { value: 'table', label: 'Table', className: optionClassName },
          { value: 'card', label: 'Card', className: optionClassName },
        ]}
        className="flex gap-1 rounded-md border border-cph-line bg-cph-paper p-0.5"
      />
    </div>
  )
}

export default function LibraryRoute() {
  const { view, sortField, sortDir } = useSearch({ from: '/library' })
  const navigate = useNavigate({ from: '/library' })
  const [importOpen, setImportOpen] = useState(false)
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set())
  // URL carries default sort params on mount, so track whether the user has
  // actually chosen a sort yet: the first header click applies ascending.
  const hasUserSorted = useRef(false)

  const { data, isLoading, isError, error } = useLibrary({ sortField, sortDir, limit: 50 })
  const items = data?.items ?? []

  const setSearch = useCallback(
    (next: Partial<{ view: 'table' | 'card'; sortField: SortField; sortDir: 'asc' | 'desc' }>) => {
      void navigate({
        to: '/library',
        search: (prev) => ({ ...prev, ...next }),
        replace: true,
      })
    },
    [navigate],
  )

  const handleSortChange = useCallback(
    (field: SortField, dir: 'asc' | 'desc') => {
      const nextDir = hasUserSorted.current ? dir : 'asc'
      hasUserSorted.current = true
      setSearch({ sortField: field, sortDir: nextDir })
    },
    [setSearch],
  )

  const toggleSelect = useCallback((id: string) => {
    setSelectedIds((prev) => {
      const next = new Set(prev)
      if (next.has(id)) {
        next.delete(id)
      } else {
        next.add(id)
      }
      return next
    })
  }, [])

  const toggleSelectAll = useCallback(() => {
    setSelectedIds((prev) => {
      if (items.length > 0 && items.every((item) => prev.has(item.id))) {
        return new Set()
      }
      return new Set(items.map((item) => item.id))
    })
  }, [items])

  return (
    <div className="p-6">
      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-bold tracking-tight">Library</h1>
        <div className="flex items-center gap-2">
          <div data-testid="sort-select">
            <CphSelect
              label="Sort by"
              options={SORT_FIELDS}
              value={sortField}
              onChange={(value) => handleSortChange(value as SortField, 'asc')}
              className="w-48"
            />
          </div>

          <ViewToggle value={view} onChange={(next) => setSearch({ view: next })} />

          <CphButton data-testid="open-import" onClick={() => setImportOpen(true)}>
            <FileUp className="mr-2 h-4 w-4" />
            Import
          </CphButton>
        </div>
      </div>

      {selectedIds.size > 0 && (
        <div className="mb-3">
          <SelectionToolbar
            selectedCount={selectedIds.size}
            onClear={() => setSelectedIds(new Set())}
          />
        </div>
      )}

      {isError ? (
        <p className="rounded-md border border-cph-error bg-cph-error-soft p-4 text-sm text-cph-error">
          Failed to load the library: {error.message}
        </p>
      ) : view === 'table' ? (
        <LibraryTable
          items={items}
          sortField={sortField}
          sortDir={sortDir}
          onSortChange={handleSortChange}
          selectedIds={selectedIds}
          onToggleSelect={toggleSelect}
          onToggleSelectAll={toggleSelectAll}
          isLoading={isLoading}
        />
      ) : (
        <LibraryCards
          items={items}
          selectedIds={selectedIds}
          onToggleSelect={toggleSelect}
          isLoading={isLoading}
        />
      )}

      <CphDialog
        isOpen={importOpen}
        onOpenChange={setImportOpen}
        title="Import documents"
        description="Upload a single PDF, or import a directory of PDFs in bulk."
      >
        <ImportDialog onClose={() => setImportOpen(false)} />
      </CphDialog>
    </div>
  )
}
