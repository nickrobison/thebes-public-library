import { describe, it, expect, afterEach, beforeEach } from 'vitest'
import { render, screen, waitFor, cleanup } from '../../test/utils/render'
import { act } from '@testing-library/react'
import { useUnsavedChanges } from './useUnsavedChanges'
import {
  createMemoryHistory,
  createRootRoute,
  createRoute,
  createRouter,
  RouterProvider,
} from '@tanstack/react-router'

// The local test routes are not part of the app's generated route tree, so the
// router's typed navigate() union only knows app paths; widen it for tests.
type TestRouter = {
  navigate: (opts: { to: string }) => Promise<unknown>
  state: { location: { pathname: string } }
}

let unmount: () => void = () => {}

function Harness({ hasUnsavedChanges }: { hasUnsavedChanges: boolean }) {
  const { showWarning, setShowWarning, confirmDiscard, cancelDiscard } =
    useUnsavedChanges(hasUnsavedChanges, {})

  return (
    <div>
      <button onClick={() => setShowWarning(true)}>open warning</button>
      <button onClick={confirmDiscard}>confirm</button>
      <button onClick={cancelDiscard}>cancel</button>
      <span data-testid="warning">{String(showWarning)}</span>
    </div>
  )
}

function setup(hasUnsavedChanges: boolean) {
  const rootRoute = createRootRoute({
    component: () => <Harness hasUnsavedChanges={hasUnsavedChanges} />,
  })
  const indexRoute = createRoute({ getParentRoute: () => rootRoute, path: '/' })
  const otherRoute = createRoute({ getParentRoute: () => rootRoute, path: '/other' })
  const routeTree = rootRoute.addChildren([indexRoute, otherRoute])
  const router = createRouter({
    routeTree,
    history: createMemoryHistory({ initialEntries: ['/'] }),
  })

  act(() => {
    unmount = render(<RouterProvider router={router} />).unmount
  })

  return { router: router as unknown as TestRouter }
}

beforeEach(async () => {
  unmount()
  cleanup()
  unmount = () => {}
  await act(async () => {})
})

afterEach(() => {
  unmount()
  cleanup()
  unmount = () => {}
})

describe('useUnsavedChanges', () => {
  it('exposes showWarning and confirmDiscard', async () => {
    setup(true)

    await waitFor(() => expect(screen.getByTestId('warning')).toHaveTextContent('false'))

    act(() => {
      screen.getByRole('button', { name: 'open warning' }).click()
    })

    expect(screen.getByTestId('warning')).toHaveTextContent('true')

    act(() => {
      screen.getByRole('button', { name: 'confirm' }).click()
    })

    expect(screen.getByTestId('warning')).toHaveTextContent('false')
  })

  it('prevents the default browser unload when there are unsaved changes', async () => {
    setup(true)

    await waitFor(() => expect(document.body.textContent).toContain('confirm'))

    const event = new Event('beforeunload', { cancelable: true })
    window.dispatchEvent(event)

    expect(event.defaultPrevented).toBe(true)
  })

  it('does not prevent the default browser unload without unsaved changes', async () => {
    setup(false)

    await waitFor(() => expect(document.body.textContent).toContain('confirm'))

    const event = new Event('beforeunload', { cancelable: true })
    window.dispatchEvent(event)

    expect(event.defaultPrevented).toBe(false)
  })

  it('blocks navigation until the user confirms or cancels discarding', async () => {
    const { router } = setup(true)

    await waitFor(() => expect(screen.getByTestId('warning')).toHaveTextContent('false'))
    await waitFor(() => expect(router.state.location.pathname).toBe('/'))

    // Confirming discards and lets the navigation through.
    const confirmed = router.navigate({ to: '/other' })
    await waitFor(() => expect(screen.getByTestId('warning')).toHaveTextContent('true'))
    expect(router.state.location.pathname).toBe('/')

    await act(async () => {
      screen.getByRole('button', { name: 'confirm' }).click()
    })

    await waitFor(() => expect(router.state.location.pathname).toBe('/other'))
    await confirmed

    // A fresh navigation is cancelled by the user, which stays put.
    const cancelled = router.navigate({ to: '/elsewhere' })
    await waitFor(() => expect(screen.getByTestId('warning')).toHaveTextContent('true'))

    await act(async () => {
      screen.getByRole('button', { name: 'cancel' }).click()
    })

    expect(router.state.location.pathname).toBe('/other')
    expect(screen.getByTestId('warning')).toHaveTextContent('false')
    expect(cancelled).toBeInstanceOf(Promise)
  })
})