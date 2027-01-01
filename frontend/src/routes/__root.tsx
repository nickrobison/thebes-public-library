import { useEffect, useState } from 'react'
import { Link, Outlet } from '@tanstack/react-router'
import { CphAppShell, CphThemeToggle } from '@nickrobison/colophon'
import { CphToaster } from '@nickrobison/colophon-notifications'

interface HealthStatus {
  status?: string
  postgresql?: string
  elasticsearch?: string
  storage?: string
}

function HealthIndicator() {
  const [health, setHealth] = useState<HealthStatus | null>(null)

  useEffect(() => {
    let cancelled = false
    fetch('/health')
      .then((response) => (response.ok ? response.json() : Promise.reject(response.status)))
      .then((data: HealthStatus) => {
        if (!cancelled) setHealth(data)
      })
      .catch(() => {
        if (!cancelled) setHealth({ status: 'unreachable' })
      })
    return () => {
      cancelled = true
    }
  }, [])

  const isUp = health?.status === 'ok'
  const label = isUp ? 'Backend OK' : health ? `Backend ${health.status ?? 'unknown'}` : 'Checking…'

  return (
    <span
      data-testid="health-indicator"
      className={`ml-auto inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-xs font-medium ${
        isUp ? 'bg-cph-success-soft text-cph-success' : 'bg-cph-accent-soft text-cph-accent-dark'
      }`}
    >
      <span
        aria-hidden="true"
        className={`h-1.5 w-1.5 rounded-full ${isUp ? 'bg-cph-success' : 'bg-cph-accent'}`}
      />
      {label}
    </span>
  )
}

export default function Root() {
  return (
    <CphAppShell
      contentMaxWidth="full"
      topBarLeading={
        <Link
          to="/library"
          search={{ view: 'table', sortField: 'title', sortDir: 'asc' }}
          className="text-lg font-semibold tracking-tight"
        >
          Thebes Public Library
        </Link>
      }
      topBarActions={
        <>
          <HealthIndicator />
          <CphThemeToggle />
        </>
      }
    >
      <Outlet />
      <CphToaster position="bottom-right" />
    </CphAppShell>
  )
}
