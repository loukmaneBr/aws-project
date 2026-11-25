# Aulara — multi-school management platform

A multi-tenant school management platform built with **React 19, Vite, React Router, Tailwind CSS 3 and Recharts**, being connected to the Aulara backend (`aulara-backend`, Spring Boot microservices behind an API gateway) one module at a time.

**Status — the app is hybrid while the migration is in progress.**

| Already served by the API (`src/api/`) | Still on in-memory mock data (resets on reload) |
|---|---|
| The public site: hero, the schools directory and cards, each school's public page, and the branded login's school name / colour / **photo** — including all school photos, which come only from the backend. **Authentication**: sign-in (school + email + password, or the Super Admin's platform login), session restore on reload, silent token refresh, logout that revokes the session, forgot-password | The dashboards, Super Admin, students / teachers / classes / timetable / attendance / grades / fees / messages, and Settings → Branding. After sign-in these screens still show mock data: the signed-in API user is matched to a mock account by email until each screen is migrated |

Run it against the backend: start the stack (`docker compose up -d --build` in `aulara-backend`, then `./scripts/reset-and-seed.sh --keep` or the two seed scripts), copy `.env.example` to `.env.local` if the API is not at `http://localhost:8080` (`VITE_API_BASE_URL`), then `npm run dev`. The public site shows a loading skeleton, then the API's data; if the server is unreachable it shows an error with **Try again**.

```bash
npm install
npm run dev        # http://localhost:5173
npm run build      # production build → dist/
npm run i18n       # regenerate the English dictionary; add -- --check to verify fr / ar
```

## Demo accounts

Every account uses the password **`demo1234`**. The login page has one-click buttons for all of them.

| Role | Email | Lands on |
|---|---|---|
| Super Admin | `superadmin@aulara.app` | Platform overview (global stats, schools, plans) |
| School Admin | `admin@horizon.edu` | School dashboard + management modules |
| Teacher | `teacher@horizon.edu` | My classes, attendance, grade entry, assignments |
| Student | `student@horizon.edu` | Schedule, grades, attendance, payments |
| Parent | `parent@horizon.edu` | Same as student, with a child switcher (2 children) |

Every school has the same four school-level accounts on its own domain (`admin@cedres.edu`, `teacher@alamal.edu`, …). Open a school's public page (`/schools/:slug`) and its **Login** button brands the sign-in screen for that school (`/login?school=<slug>`): the school's own photo fills the panel beside the login box (a banner above the form on phones) and its colour replaces Ocean.
`Sahara Tech School` is **suspended** — its users cannot sign in, and it is hidden from the public site.

## Multi-tenancy

- Nine schools are generated deterministically (`src/data/mock/`), each with its own levels, classes, staff, students, parents, timetable, attendance, grades, invoices, announcements and messages.
- Every tenant-owned record carries a `schoolId`. Pages never read the database directly: they go through **`useCollection(name)`**, which filters reads to the current school and stamps writes with its id. That single door is what isolates schools from each other.
- The current school comes from `TenantContext`: everyone is pinned to their own school, except the **Super Admin**, who picks one in the top-bar **school switcher** (or none = platform view). Selecting a school gives the Super Admin the full School Admin experience for it.
- Creating a school (Super Admin → Schools → Add school) provisions an empty tenant plus its first admin. Suspending it blocks sign-in and shows a notice to anyone already inside.

## Role-based route guards

`src/routes/ProtectedRoute.jsx` provides three composable layout-route guards, wired in `src/App.jsx`:

| Guard | Effect |
|---|---|
| `<ProtectedRoute />` | must be signed in, otherwise → `/login` (and back afterwards) |
| `<ProtectedRoute roles={[…]} />` | must have one of the roles, otherwise → the user's dashboard |
| `<RequireSchool />` | a school must be in context (Super Admin is asked to pick one) |

Pages are code-split with `React.lazy`; the public site and auth stay in the main bundle.

## Design system

### Brand palette

All colours are **CSS variables** in [`src/styles/tokens.css`](src/styles/tokens.css) (stored as `R G B` channels so opacity modifiers like `bg-primary-500/85` still work) and are mapped to utilities in [`tailwind.config.js`](tailwind.config.js). Components only ever use the utilities — never a hex value.

| Role | Colour | Used for |
|---|---|---|
| `primary` | **Ocean** `#17A8CF` | buttons, links, active nav, hero overlay — *re-themed per school* |
| `secondary` | **Violet** `#7545C6` | heading accents, gradients, secondary buttons, plan / premium badges, footer |
| `accent-1` | **Orchid** `#CF74B8` | highlights, tags, avatars, one stat-card accent |
| `accent-2` | **Lime** `#93E95C` | positive highlights, progress, growth indicators |
| `accent-3` | **Coral** `#EE4545` | attention items, notification dots and unread counters, CTA buttons |

Each role has shades **50–900** (500 is the exact brand colour) and an `on` token — the text colour that sits on that fill: **white on Ocean / Violet / Coral, dark slate on Orchid / Lime** (`text-primary-on`, `text-accent-2-on`, …).
Status colours are a separate group — `success` (green), `warning` (amber), `danger` (red), `info` (blue) — so a Coral accent is never mistaken for an error; statuses always pair colour with an icon or text. Surfaces stay white and `slate-50`; text is `slate-900` / `slate-600`.

### Where each colour appears

- **Hero** — the photo with a single Ocean overlay, 85% fading to transparent (mirrored in RTL; an even Ocean wash on phones). No dark scrims, corner shading or text shadows: the photo stays clear. The stats sit on white cards.
- **School photos** — a school's public page and its branded login show the cover photo clean, with no overlay; the name, tagline and login button sit on the page (or on a white card) instead of on the photo.
- **Page headers** — dashboard headers use the soft Ocean → Violet tint so white stays dominant.
- **Buttons** — primary = Ocean, `secondary` = Violet, `outline` = white with an Ocean border, `cta` = Coral (used sparingly: Add school, Pay, Send message, Login to a school).
- **Stat cards** — one accent each (Ocean, Violet, Orchid, Lime), tinted 50-shade icon circle and a coloured top border.
- **Levels** — Primary = Ocean, Middle = Violet, High = Orchid, Vocational = Lime (Kindergarten = Coral), on school-card badges and in charts.
- **Charts** — series order Ocean, Violet, Orchid, Lime, Coral (see below).
- **Timetable** — subjects rotate through the five colours: soft 100 background, deep text, 4px start border in the full colour.
- **Avatars** rotate through the five colours · **About-page feature icons** one colour each · **decorative blobs and section dividers** use Ocean / Violet / Orchid at 10–20% opacity on white · **footer** is deep Violet with Orchid and Lime hovers · **notification dots and unread counters** are Coral.

### Per-school theming

A school's chosen colour replaces **`primary` only** — `useSchoolTheme` (in the dashboard shell, the school's public page and its branded login) rewrites `--primary-50…900` and `--primary-on` on `<html>`, so portalled UI such as modals and toasts follows too. Secondary, the accents and the status colours stay shared, and the Aulara logo stays Ocean.

Schools pick a preset (Teal, Emerald, Amber) or any custom colour in **Settings → Branding**. A custom colour becomes the 500 step and the other shades are generated from it (`src/theme/scale.js`); the picker shows the live contrast for button text and for links, and switches button text to dark slate when white would be unreadable. Presets deliberately avoid the shared hues (violet, orchid, lime, coral) so a re-themed school still has distinguishable chart series.

### Charts

Chart colours are the same tokens, referenced as `rgb(var(--primary-500))`, so they follow a school's theme. The fixed order is Ocean, Violet, Orchid, **Lime-600** and **Coral-400**: bright Lime-500 is only 1.5:1 on white, and Lime beside Coral is a red-green pair, so those two use steps that keep a lightness gap. Validated with the dataviz palette checker (worst adjacent colour-blind ΔE 9.9, target ≥ 8). Ocean and Coral-400 marks sit below 3:1 on white, so every chart has a legend and a chart ⇄ table toggle. Other rules: thin marks, ≤ 24px bars with rounded data ends, hairline solid grid, one y-axis (never dual-axis), one series = brand colour.

### Dark mode

A sun / moon button in the public navbar, the login screens and the dashboard top bar flips between light and dark; **Settings → Appearance** adds *Match my device*. Until someone chooses, the app follows the operating system. The choice is kept in `localStorage` (`aulara.scheme`) and applied as `data-scheme="dark"` on `<html>` — by an inline script in `index.html` before first paint (no white flash) and then by [`ColorSchemeContext`](src/context/ColorSchemeContext.jsx). It is independent of a school's colour: every school theme works in both schemes.

How it is built, so new components get it for free:

- **Neutrals flip through variables.** `slate-*`, `surface` and `surface-muted` are CSS variables ([`tokens.css`](src/styles/tokens.css)); the dark scheme swaps their values, so `text-slate-600`, `border-slate-100`, `bg-slate-100`… need no `dark:` variant. Use **`bg-surface`, never `bg-white`**, for cards, inputs, menus and modals (`bg-white` is only for things that must stay white, like a toggle knob or the white hero button). Modal backdrops use `bg-scrim`.
- **Brand tints get explicit `dark:` variants.** A light tint or its dark text becomes a translucent 500 fill and a lighter step: `bg-primary-50` → `dark:bg-primary-500/10`, `bg-X-100` → `/15`, `bg-X-200` → `/25`, `border-X-200` → `dark:border-X-500/30`, `text-X-700` → `dark:text-X-300` (600→400, 800→200). Because they are built from the 500 / 300 steps, they follow a school's re-themed primary automatically.
- **Solid fills do not change** — buttons, the hero, footer, avatars and badges' fills already work on dark, and `on-*` text stays as it is.
- Charts read the same variables (`rgb(var(--slate-100))` for the grid…), shadows use a `--shadow` colour (black in dark), the focus-ring offset follows the surface, and the native controls (date pickers, scrollbars) follow `color-scheme`.
- **Printing stays light** — every dark rule is scoped to `@media screen`, so report cards print normally.

Contrast in dark: body text (`slate-600`) is ~12:1 on the surface, muted text (`slate-500`) ~7:1, icons and placeholders ~3.8:1. The Violet chart series is ~2.9:1 on the dark surface (just under 3:1 for marks), which the legend and chart ⇄ table toggle cover, like Ocean and Coral on white.

### Accessibility

Verified with an axe-core (WCAG 2.1 A/AA) sweep, **in both light and dark**, across the Super Admin, School Admin, teacher and parent screens, the public pages (landing, school pages, branded and default login) and re-themed schools: labelled controls, dialog focus trap and restore, skip links, `aria-sort` / `aria-current`, focus-to-first-error, keyboard-focusable scroll regions (the weekly timetable), reduced-motion support, print styles for report cards.
Tinted surfaces use a 50/100 background with 700/800 text, which is AA for all five palettes (the timetable uses 800 text rather than 600, because 600 on a 100 tint is only ~3.4:1 for Ocean and ~3:1 for Lime).

**Known exception:** white on Ocean `#17A8CF` — the brand button pairing — is **2.8:1**, below AA for small text (Coral with white would be 3.8:1, so the `cta` button uses Coral-600 at 5.2:1). To make primary buttons AA, use `bg-primary-700` in [`Button.jsx`](src/components/ui/Button.jsx) (5.6:1). It is the only contrast finding the audit reports.

## Internationalisation (EN / FR / AR)

- `t('key', 'English text', { vars })` — the English lives next to the key in the source; `npm run i18n` extracts it to `src/i18n/locales/en.js`, so English can never drift. `fr.js` and `ar.js` hold the translations.
- `npm run i18n -- --check --list` reports untranslated keys and translations that use unknown `{placeholders}`.
- Choosing Arabic sets `<html dir="rtl">`. The UI uses logical properties (`ms-`, `pe-`, `start-`, `text-start`, `rtl:` variants) so the layout mirrors — sidebar, hero gradients, arrows, drawers.
- Dates, numbers and currencies use `Intl` per language (Arabic keeps Latin digits).
- Mock *content* (school descriptions, announcement bodies, plan features) is intentionally English-only.

## Project structure

```
src/
  styles/        tokens.css — every colour, as CSS variables
  theme/         chartTheme (chart colours), schoolTheme + scale (per-school colour → shades)
  components/
    ui/          Button, Badge, Card, Modal, Tabs, Input…, DataTable, StatCard, ThemePicker, Decor, …
    charts/      ChartCard (+ table view), TrendChart, BarsChart, DonutChart
    layout/      Sidebar, Topbar, School / child switchers, notifications, user menu
    landing/     Navbar, Hero, SchoolsSection, About, Contact, Footer, SectionHeading
    resource/    ResourcePage — config-driven CRUD table + modal + confirm
    timetable/   TimetableGrid (week grid on desktop, day view on mobile)
    …
  context/       Auth, Tenant, Data (mock DB), I18n, ColorScheme (light / dark), Toast
  hooks/         useCollection (tenant-scoped data), useSchoolTheme, useColorScheme, useForm, useInView, …
  layouts/       PublicLayout, AuthLayout, DashboardLayout
  routes/        ProtectedRoute, GuestRoute, RequireSchool
  pages/         public, auth, dashboard, superadmin, management, timetable,
                 attendance, grades, fees, communication, teacher, settings
  data/mock/     seeded generators (schools, people, timetable, grades, invoices, …)
  i18n/locales/  en (generated), fr, ar
  utils/         format, dates, grades, stats, tones, constants
```

## Notes and known limitations

- Data lives in React state — reloading resets it. Swapping `DataContext` for API calls is the intended next step; pages already go through `useCollection`.
- The Roles & permissions matrix in Settings is saved but not yet enforced; access is decided by the fixed role guards.
- Payments are a demo (no card details are collected); emails and reminders are simulated with toasts.
- Charts are drawn left-to-right even in RTL (the time axis is not mirrored).
- The session (1-hour access token + rotating refresh token; the Super Admin's is a 24-hour token with no refresh) is kept in `localStorage`, so a reload stays signed in — readable by any script on the page, the usual single-page-app trade-off. `httpOnly` cookies would need a backend change.
- A school's cover photo is a URL (Unsplash by default); the branded login re-crops Unsplash URLs to fit its panel and uses any other URL as it is.
- Landing photos are hot-linked from Unsplash; each falls back to a tinted placeholder if it fails to load.
