# Frontend

React 19 + Vite + TanStack Router/Query UI for the Thebes Public Library,
built on the [colophon](https://github.com/nickrobison/colophon) design system.

## Prerequisites

The colophon design-system packages (`@nickrobison/colophon`, `-forms`,
`-table`, `-pdf`) are consumed from source via pnpm `link:` dependencies, which
resolve to `../../colophon/packages/*` — i.e. the colophon repo must be cloned
**as a sibling directory** of this repo:

```
parent/
├── colophon/                  # github.com/nickrobison/colophon
└── thebes-public-library/     # this repo
```

Colophon requires React 19 (its peer dependency is `^19`), which is why this
frontend pins React 19.

## Setup

```bash
pnpm install          # from frontend/ (creates the link: symlinks)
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
- `vitest.config.ts` resolves `react`/`react-dom` to this package's installs
  and inlines the linked colophon sources so all packages share one React
  instance (removing the aliases breaks the table/pdf tests with a
  duplicate-React `useRef` crash).
