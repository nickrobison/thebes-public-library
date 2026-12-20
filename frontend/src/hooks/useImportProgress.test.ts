import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { act } from '@testing-library/react'
import { renderHook } from '../../test/utils/render'
import { useImportProgress } from './useImportProgress'

class FakeWebSocket {
  static readonly CONNECTING = 0
  static readonly OPEN = 1
  static readonly CLOSING = 2
  static readonly CLOSED = 3
  static instances: FakeWebSocket[] = []

  url: string
  readyState = FakeWebSocket.CONNECTING
  onopen: ((event: Event) => void) | null = null
  onmessage: ((event: MessageEvent) => void) | null = null
  onerror: ((event: Event) => void) | null = null
  onclose: ((event: CloseEvent) => void) | null = null
  close = vi.fn(() => {
    this.readyState = FakeWebSocket.CLOSED
    this.onclose?.({} as CloseEvent)
  })

  constructor(url: string) {
    this.url = url
    FakeWebSocket.instances.push(this)
  }

  emitOpen() {
    this.readyState = FakeWebSocket.OPEN
    this.onopen?.(new Event('open'))
  }

  emitMessage(payload: unknown) {
    this.onmessage?.({ data: JSON.stringify(payload) } as MessageEvent)
  }
}

describe('useImportProgress', () => {
  beforeEach(() => {
    FakeWebSocket.instances = []
    vi.stubGlobal('WebSocket', FakeWebSocket)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('connects to the job stream and tracks live stage events', () => {
    const { result } = renderHook(() => useImportProgress('job-42'))

    expect(FakeWebSocket.instances).toHaveLength(1)
    expect(FakeWebSocket.instances[0].url).toContain('/api/v1/imports/job-42/stream')
    expect(result.current.connected).toBe(false)

    act(() => FakeWebSocket.instances[0].emitOpen())
    expect(result.current.connected).toBe(true)

    act(() =>
      FakeWebSocket.instances[0].emitMessage({
        jobId: 'job-42',
        stage: 'TEXT_EXTRACTION',
        status: 'RUNNING',
        detail: 'Started TEXT_EXTRACTION',
        timestamp: '2026-01-01T00:00:01Z',
      }),
    )

    expect(result.current.status).toBe('RUNNING')
    expect(result.current.stage).toBe('TEXT_EXTRACTION')
    expect(result.current.detail).toBe('Started TEXT_EXTRACTION')
    expect(result.current.events).toHaveLength(1)
  })

  it('closes the socket after a terminal event', () => {
    const { result } = renderHook(() => useImportProgress('job-42'))
    const socket = FakeWebSocket.instances[0]
    act(() => socket.emitOpen())

    act(() =>
      socket.emitMessage({
        jobId: 'job-42',
        stage: 'COMPLETED',
        status: 'COMPLETED',
        detail: 'Workflow completed',
        timestamp: '2026-01-01T00:00:02Z',
      }),
    )

    expect(result.current.status).toBe('COMPLETED')
    expect(socket.close).toHaveBeenCalledTimes(1)
    expect(result.current.connected).toBe(false)
  })

  it('surfaces server error payloads and closes the socket', () => {
    const { result } = renderHook(() => useImportProgress('missing-job'))
    const socket = FakeWebSocket.instances[0]
    act(() => socket.emitMessage({ error: 'Import job not found: missing-job' }))

    expect(result.current.error).toBe('Import job not found: missing-job')
    expect(socket.close).toHaveBeenCalledTimes(1)
  })

  it('does not connect when import id is null', () => {
    const { result } = renderHook(() => useImportProgress(null))
    expect(FakeWebSocket.instances).toHaveLength(0)
    expect(result.current.status).toBeNull()
  })
})
