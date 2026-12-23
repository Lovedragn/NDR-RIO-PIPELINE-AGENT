# Design System — Dellivery NDR Rescue

Precision light-mode **Operate** control tower built for scan speed, keyboard navigation, and trustworthy operational decisions.

## Color Tokens

- **Primary (Trust Blue):** `#2563EB` — primary buttons, active nav, focus rings, interactive links.
- **Accent (Signal Orange):** `#EA580C` — high-priority attention / escalation cues (used sparingly).
- **Canvas:** `#F8FAFC` — main app background.
- **Sidebar / Toolbar Layer:** `#F1F5F9` — restrained cool-slate secondary surface with `1px` `#E2E8F0` border.
- **Card / Surface:** `#FFFFFF` — data tables, thread panels, form containers.
- **Foreground:** `#0F172A` — primary text and headings.
- **Muted Foreground:** `#475569` — secondary labels and helper text (≥4.5:1 contrast on white/slate).
- **Border:** `#E2E8F0` — hairline structural dividers.
- **Semantic Statuses:**
  - Rescued / Verified: `#059669` (`emerald-700` on `emerald-50`)
  - Waiting / Collecting: `#D97706` (`amber-800` on `amber-50`)
  - Info / Outbound: `#0284C7` (`sky-700` on `sky-50`)
  - Escalated / Destructive: `#DC2626` (`rose-700` on `rose-50`)

## Typography

- **UI & Body:** `Inter` (`next/font/google`) with fixed rem scale and `tabular-nums` on all counts, amounts, AWBs, and confidence scores.
- **Data IDs / Codes:** `JetBrains Mono` strictly for AWBs, NDR IDs, idempotency keys, and masked phone strings.
- Base body: `14px–15px` (tables `13px`), headings tight tracking (`-0.02em`), line-height `1.5`.

## Craft Rules

- No kicker/eyebrow labels above headings.
- No colored `border-left` / `border-right` strips thicker than `1px` on cards or alerts.
- No emojis as UI icons; use `lucide-react` consistently.
- Flat, hairline-bordered elevation; soft offset shadow only for floating drawers and popovers.
- Transitions `150–200ms ease`, honoring `prefers-reduced-motion`.
- Responsive breakpoints: `375px`, `768px`, `1024px`, `1440px` (sidebar collapses to slide-over drawer below `lg`).
