# Frontend

React 19 + Vite + TanStack Router/Query UI for the Thebes Public Library,
built on the [colophon](https://github.com/nickrobison/colophon) design system.

## Prerequisites

Colophon design-system packages are consumed from npm (currently `^0.3.0`):
`@nickrobison/colophon`, `-config`, `-forms`, `-notifications`, `-table`, `-pdf`.
Colophon requires React 19 (its peer dependency is `^19`), which is why this
frontend pins React 19.

## Setup

```bash
pnpm install          # from frontend/ (installs npm deps incl. colophon)
npm run dev           # Vite dev server on :3000 (proxies /api → :8080)
```

## Scripts

| Script | Purpose |
|--------|---------|
| `npm run dev` | Dev server on :3000 (proxies `/api`, `/health`, `/q` to :8080) |
| `npm run build` | `tsc --noEmit` + production bundle → `dist/` |
| `npm run test` | Unit tests (vitest, jsdom) |
| `npm run test:e2e` | Playwright suite (needs the Quarkus backend running on :8080) |

## Notes

- The port (3000) is pinned in `vite.config.mts`, the backend's CORS
  allow-list, and `playwright.config.ts` — change all three together.
