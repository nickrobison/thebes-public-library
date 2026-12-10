import { describe, it, expect, vi } from 'vitest'
import { render, screen, fireEvent } from '../../../test/utils/render'
import { CphSplitPane } from '@nickrobison/colophon'

type SplitPaneProps = Parameters<typeof CphSplitPane>[0]

/**
 * `CphSplitPane` is a colophon primitive: it ships no `data-testid`s, so this
 * suite targets its public DOM contract instead — the `separator` role with an
 * accessible name, and the `.cph-split-pane__primary` / `__secondary` panes.
 * `primaryPercent` is controlled, so the keyboard handlers step from the prop
 * value (not from internal state) and every commit clamps into
 * `[minPrimaryPercent, maxPrimaryPercent]`.
 */
function renderPane(props: Partial<SplitPaneProps> = {}) {
  const onPrimaryPercentChange = vi.fn()
  render(
    <CphSplitPane
      aria-label="Resize panes"
      primary={<div data-testid="split-pane-left-content">Left</div>}
      secondary={<div data-testid="split-pane-right-content">Right</div>}
      primaryPercent={30}
      onPrimaryPercentChange={onPrimaryPercentChange}
      {...props}
    />,
  )
  const divider = screen.getByRole('separator', { name: 'Resize panes' })
  const primary = screen.getByTestId('split-pane-left-content').parentElement
  return { onPrimaryPercentChange, divider, primary }
}

describe('SplitPane', () => {
  it('renders both panes and the divider', () => {
    renderPane()

    expect(document.querySelector('.cph-split-pane')).not.toBeNull()
    expect(screen.getByTestId('split-pane-left-content')).toHaveTextContent('Left')
    expect(screen.getByTestId('split-pane-right-content')).toHaveTextContent('Right')
    expect(screen.getByRole('separator', { name: 'Resize panes' })).toBeInTheDocument()
  })

  it('reports percent changes from arrow key navigation', () => {
    const { divider, onPrimaryPercentChange } = renderPane()

    fireEvent.keyDown(divider, { key: 'ArrowLeft' })
    expect(onPrimaryPercentChange).toHaveBeenLastCalledWith(25)

    fireEvent.keyDown(divider, { key: 'ArrowRight' })
    expect(onPrimaryPercentChange).toHaveBeenLastCalledWith(35)
  })

  it('supports a custom keyboard step', () => {
    const { divider, onPrimaryPercentChange } = renderPane({ keyboardStep: 10 })

    fireEvent.keyDown(divider, { key: 'ArrowRight' })
    expect(onPrimaryPercentChange).toHaveBeenLastCalledWith(40)
  })

  it('clamps the reported percent into the allowed range', () => {
    const { divider, onPrimaryPercentChange } = renderPane({ primaryPercent: 80 })

    // 80 is already past the default max (70); both directions clamp to it.
    fireEvent.keyDown(divider, { key: 'ArrowRight' })
    expect(onPrimaryPercentChange).toHaveBeenLastCalledWith(70)

    fireEvent.keyDown(divider, { key: 'ArrowLeft' })
    expect(onPrimaryPercentChange).toHaveBeenLastCalledWith(70)
  })

  it('exposes the current percent on the divider and primary pane', () => {
    const { divider, primary } = renderPane({ primaryPercent: 30 })

    expect(divider).toHaveAttribute('aria-valuenow', '30')
    expect(divider).toHaveAttribute('aria-valuemin', '15')
    expect(divider).toHaveAttribute('aria-valuemax', '70')
    expect(primary).toHaveStyle({ flexBasis: '30%' })
  })

  it('moves the split to the bounds on Home and End', () => {
    const { divider, onPrimaryPercentChange } = renderPane({ primaryPercent: 30 })

    fireEvent.keyDown(divider, { key: 'Home' })
    expect(onPrimaryPercentChange).toHaveBeenLastCalledWith(15)

    fireEvent.keyDown(divider, { key: 'End' })
    expect(onPrimaryPercentChange).toHaveBeenLastCalledWith(70)
  })
})
