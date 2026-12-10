import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { useState, type ReactElement } from 'react'
import { render, screen, fireEvent, waitFor, within, cleanup } from '../../../test/utils/render'
import { MetadataPanel } from './MetadataPanel'
import { server } from '../../../test/setup'
import { http, HttpResponse } from 'msw'
import {
  createMemoryHistory,
  createRootRoute,
  createRoute,
  createRouter,
  RouterProvider,
} from '@tanstack/react-router'

const mounted: Array<() => void> = []

// The local test routes are not part of the app's generated route tree, so the
// router's typed navigate() union only knows app paths; widen it for tests.
type TestRouter = {
  navigate: (opts: { to: string }) => Promise<unknown>
  state: { location: { pathname: string } }
}

function renderPanel(component: () => ReactElement = () => <MetadataPanel documentId="doc-1" />): TestRouter {
  const rootRoute = createRootRoute({
    component,
  })
  const indexRoute = createRoute({ getParentRoute: () => rootRoute, path: '/' })
  const otherRoute = createRoute({ getParentRoute: () => rootRoute, path: '/other' })
  const elsewhereRoute = createRoute({ getParentRoute: () => rootRoute, path: '/elsewhere' })
  const routeTree = rootRoute.addChildren([indexRoute, otherRoute, elsewhereRoute])
  const router = createRouter({
    routeTree,
    history: createMemoryHistory({ initialEntries: ['/'] }),
  })

  const result = render(<RouterProvider router={router} />)
  mounted.push(result.unmount)

  return router as unknown as TestRouter
}

function unmountAll() {
  mounted.forEach((unmount) => unmount())
  mounted.length = 0
}

const documentResponse = {
  id: 'doc-1',
  title: 'The Odyssey',
  authors: 'Homer',
  publicationYear: 800,
  version: 3,
}

function metadataHandlers() {
  return [
    http.get('/api/v1/documents/:id', () => HttpResponse.json(documentResponse)),
    http.put('/api/v1/documents/:id', async ({ request }) => {
      const body = (await request.json()) as { version?: number }
      return HttpResponse.json({ id: 'doc-1', version: (body.version ?? 3) + 1, status: 'updated' })
    }),
  ]
}

beforeEach(() => {
  unmountAll()
  vi.clearAllMocks()
})

afterEach(() => {
  unmountAll()
  cleanup()
})

describe('MetadataPanel', () => {
  it('renders a loading skeleton while the document loads', async () => {
    server.use(http.get('/api/v1/documents/:id', () => new Promise(() => {})))

    renderPanel()

    await waitFor(() => expect(document.querySelector('.animate-pulse')).toBeInTheDocument())
  })

  it('renders an error state when loading fails', async () => {
    server.use(http.get('/api/v1/documents/:id', () => new HttpResponse('boom', { status: 500 })))

    renderPanel()

    await waitFor(() => expect(screen.getByText('Error loading metadata')).toBeInTheDocument())
  })

  it('renders the document fields and version', async () => {
    server.use(...metadataHandlers())

    renderPanel()

    await waitFor(() => expect(screen.getByText('Bibliographic Metadata')).toBeInTheDocument())
    expect(screen.getByDisplayValue('The Odyssey')).toBeInTheDocument()
    expect(screen.getByDisplayValue('Homer')).toBeInTheDocument()
    expect(screen.getByText('Version: 3')).toBeInTheDocument()
  })

  it('opens the metadata editor modal from the Edit All button', async () => {
    server.use(...metadataHandlers())

    renderPanel()

    fireEvent.click(await screen.findByRole('button', { name: 'Edit All' }))

    expect(await screen.findByRole('dialog', { name: 'Edit Bibliographic Metadata' })).toBeInTheDocument()

    fireEvent.click(
      within(screen.getByRole('dialog', { name: 'Edit Bibliographic Metadata' })).getByRole('button', {
        name: 'Cancel',
      }),
    )
    await waitFor(() =>
      expect(screen.queryByRole('dialog', { name: 'Edit Bibliographic Metadata' })).not.toBeInTheDocument(),
    )
  })

  it('shows unsaved changes after editing a field and clears them on save', async () => {
    server.use(...metadataHandlers())

    renderPanel()

    await screen.findByText('Bibliographic Metadata')

    fireEvent.change(screen.getByDisplayValue('The Odyssey'), { target: { value: 'The Iliad' } })

    expect(await screen.findByText('Unsaved changes')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Save Changes' }))

    await waitFor(() => expect(screen.queryByText('Unsaved changes')).not.toBeInTheDocument())
  })

  it('saves edited metadata through the modal and closes it', async () => {
    const put = vi.fn()
    server.use(
      http.get('/api/v1/documents/:id', () =>
        HttpResponse.json({ id: 'doc-1', title: 'The Odyssey', authors: 'Homer', publicationYear: 800, version: 3 }),
      ),
      http.put('/api/v1/documents/:id', async ({ request }) => {
        put(true)
        return HttpResponse.json({ id: 'doc-1', version: 4, status: 'updated' })
      }),
    )

    renderPanel()

    fireEvent.click(await screen.findByRole('button', { name: 'Edit All' }))
    const dialog = await screen.findByRole('dialog', { name: 'Edit Bibliographic Metadata' })

    const titleInput = within(dialog).getByDisplayValue('The Odyssey') as HTMLInputElement
    fireEvent.change(titleInput, { target: { value: 'The Iliad' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Save Changes' }))

    await waitFor(() =>
      expect(screen.queryByRole('dialog', { name: 'Edit Bibliographic Metadata' })).not.toBeInTheDocument(),
    )
    expect(put).toHaveBeenCalledTimes(1)
  })

  it('guards navigation: cancelling keeps the user on the page', async () => {
    server.use(...metadataHandlers())

    const router = renderPanel()

    await screen.findByText('Bibliographic Metadata')

    fireEvent.change(screen.getByDisplayValue('The Odyssey'), { target: { value: 'The Iliad' } })
    expect(await screen.findByText('Unsaved changes')).toBeInTheDocument()

    const navigation = router.navigate({ to: '/other' })
    await waitFor(() => expect(screen.getByRole('dialog', { name: 'Unsaved Changes' })).toBeInTheDocument())

    fireEvent.click(
      within(screen.getByRole('dialog', { name: 'Unsaved Changes' })).getByRole('button', { name: 'Cancel' }),
    )

    expect(router.state.location.pathname).toBe('/')
    expect(screen.getByDisplayValue('The Iliad')).toBeInTheDocument()
    expect(navigation).toBeInstanceOf(Promise)
  })

  it('guards navigation: discarding lets the user leave', async () => {
    server.use(...metadataHandlers())

    const router = renderPanel()

    await screen.findByText('Bibliographic Metadata')

    fireEvent.change(screen.getByDisplayValue('The Odyssey'), { target: { value: 'The Iliad' } })
    expect(await screen.findByText('Unsaved changes')).toBeInTheDocument()

    const navigation = router.navigate({ to: '/other' })
    await waitFor(() => expect(screen.getByRole('dialog', { name: 'Unsaved Changes' })).toBeInTheDocument())

    fireEvent.click(screen.getByRole('button', { name: 'Discard Changes' }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/other'))
    await navigation
  })

  it('renders a placeholder state when the document has no metadata', async () => {
    server.use(http.get('/api/v1/documents/:id', () => HttpResponse.json(null)))

    renderPanel()

    await waitFor(() => expect(screen.getByText('No metadata available')).toBeInTheDocument())
  })

  it('keeps edits dirty and the save action enabled when the save fails', async () => {
    server.use(
      http.get('/api/v1/documents/:id', () => HttpResponse.json(documentResponse)),
      http.put('/api/v1/documents/:id', () => new HttpResponse('conflict', { status: 409 })),
    )

    renderPanel()

    await screen.findByText('Bibliographic Metadata')
    fireEvent.change(screen.getByDisplayValue('The Odyssey'), { target: { value: 'The Iliad' } })
    expect(await screen.findByText('Unsaved changes')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Save Changes' }))

    // The mutation rejects, so the panel must not report success: the edits
    // stay dirty and the user can retry.
    await waitFor(() => expect(screen.getByText("Couldn't save — retry")).toBeInTheDocument())
    expect(screen.getByText('Unsaved changes')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save Changes' })).toBeEnabled()
    expect(screen.getByDisplayValue('The Iliad')).toBeInTheDocument()
  })

  it('reloads the form when the document changes', async () => {
    function SwitchingPanel() {
      const [documentId, setDocumentId] = useState('doc-1')
      return (
        <div>
          <button type="button" onClick={() => setDocumentId('doc-2')}>
            Switch document
          </button>
          <MetadataPanel documentId={documentId} />
        </div>
      )
    }

    server.use(
      http.get('/api/v1/documents/:id', ({ params }) =>
        HttpResponse.json(
          params.id === 'doc-2'
            ? { id: 'doc-2', title: 'The Iliad', version: 1 }
            : documentResponse,
        ),
      ),
    )

    renderPanel(SwitchingPanel)

    await screen.findByDisplayValue('The Odyssey')
    fireEvent.click(screen.getByRole('button', { name: 'Switch document' }))

    await waitFor(() => expect(screen.getByDisplayValue('The Iliad')).toBeInTheDocument())
  })
})