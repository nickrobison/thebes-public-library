import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { RouterProvider } from '@tanstack/react-router'
import {
  CphProvider,
  accessibilityDomain,
  coreDomain,
  interactionDomain,
} from '@nickrobison/colophon'
import { formsDomain } from '@nickrobison/colophon-forms'
import { pdfDomain } from '@nickrobison/colophon-pdf'
import { tableDomain } from '@nickrobison/colophon-table'
import { CphConfigProvider } from '@nickrobison/colophon-config'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { router } from './routes'
import './index.css'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
})

/**
 * Every colophon package augments CphConfigRegistry, so explicit registration
 * must include each package's domain. `core` carries theme/density; `pdf` owns
 * the reader's zoom bounds and density/theme presets; `table` and `forms` are
 * descriptor-only for now.
 */
const cphDomains = {
  core: coreDomain,
  accessibility: accessibilityDomain,
  interaction: interactionDomain,
  forms: formsDomain,
  table: tableDomain,
  pdf: pdfDomain,
} as const

const cphConfig = {
  pdf: {
    minZoom: 0.25,
    maxZoom: 4,
  },
} as const

const container = document.getElementById('root')
if (!container) throw new Error('Root element not found')

createRoot(container).render(
  <StrictMode>
    <CphConfigProvider domains={cphDomains} config={cphConfig}>
      <CphProvider>
        <QueryClientProvider client={queryClient}>
          <RouterProvider router={router} />
        </QueryClientProvider>
      </CphProvider>
    </CphConfigProvider>
  </StrictMode>,
)
