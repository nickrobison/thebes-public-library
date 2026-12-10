import { describe, it, expect, vi } from 'vitest'
import { render, screen, fireEvent, waitFor } from '../../../test/utils/render'
import userEvent from '@testing-library/user-event'
import { DocumentActions } from './DocumentActions'

describe('DocumentActions', () => {
  it('renders the trigger button', () => {
    render(<DocumentActions />)
    expect(screen.getByRole('button', { name: 'Document Actions' })).toBeInTheDocument()
  })

  it('does not render the menu when closed', () => {
    render(<DocumentActions />)
    expect(screen.queryByRole('menu')).not.toBeInTheDocument()
  })

  it('opens the menu and runs the chosen action', async () => {
    const onEditMetadata = vi.fn()
    const onViewProcessingHistory = vi.fn()
    const onAddArtifact = vi.fn()
    render(
      <DocumentActions
        onEditMetadata={onEditMetadata}
        onViewProcessingHistory={onViewProcessingHistory}
        onAddArtifact={onAddArtifact}
      />,
    )

    fireEvent.click(screen.getByRole('button', { name: 'Document Actions' }))
    expect(await screen.findByRole('menu', { name: 'Document Actions' })).toBeInTheDocument()

    fireEvent.click(screen.getByRole('menuitem', { name: 'Add Artifact' }))
    expect(onAddArtifact).toHaveBeenCalledTimes(1)
    expect(onEditMetadata).not.toHaveBeenCalled()
    expect(onViewProcessingHistory).not.toHaveBeenCalled()
    await waitFor(() => expect(screen.queryByRole('menu')).not.toBeInTheDocument())
  })

  it('closes on Escape', async () => {
    const onEditMetadata = vi.fn()
    render(<DocumentActions onEditMetadata={onEditMetadata} />)

    fireEvent.click(screen.getByRole('button', { name: 'Document Actions' }))
    expect(await screen.findByRole('menu', { name: 'Document Actions' })).toBeInTheDocument()

    fireEvent.keyDown(screen.getByRole('menu'), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('menu')).not.toBeInTheDocument())
  })

  it('closes on outside pointerdown', async () => {
    const user = userEvent.setup()
    const onEditMetadata = vi.fn()
    render(<DocumentActions onEditMetadata={onEditMetadata} />)

    await user.click(screen.getByRole('button', { name: 'Document Actions' }))
    expect(await screen.findByRole('menu', { name: 'Document Actions' })).toBeInTheDocument()

    await user.click(document.body)
    await waitFor(() => expect(screen.queryByRole('menu')).not.toBeInTheDocument())
  })

  it('runs actions through optional handlers when none are provided', async () => {
    render(<DocumentActions />)

    fireEvent.click(screen.getByRole('button', { name: 'Document Actions' }))
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Edit Metadata' }))
    await waitFor(() => expect(screen.queryByRole('menu')).not.toBeInTheDocument())

    fireEvent.click(screen.getByRole('button', { name: 'Document Actions' }))
    fireEvent.click(await screen.findByRole('menuitem', { name: 'View Processing History' }))
    await waitFor(() => expect(screen.queryByRole('menu')).not.toBeInTheDocument())

    fireEvent.click(screen.getByRole('button', { name: 'Document Actions' }))
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Add Artifact' }))
  })
})
