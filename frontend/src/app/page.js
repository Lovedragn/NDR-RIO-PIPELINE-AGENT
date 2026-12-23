import Link from "next/link";
import {
  ArrowRight,
  CheckCircle2,
  Lock,
  MessageSquareText,
  ShieldCheck,
  Zap,
} from "lucide-react";

const SNAPSHOT_ROWS = [
  {
    awb: "DLV100004",
    brand: "KalaWear",
    detail: "Hindi · Reschedule tomorrow evening",
    state: "Reattempt booked",
    tone: "border-emerald-300 text-emerald-800",
  },
  {
    awb: "DLV100002",
    brand: "VedaGlow",
    detail: "Tamil · Structured address card sent",
    state: "Collecting details",
    tone: "border-amber-300 text-amber-800",
  },
  {
    awb: "DLV100005",
    brand: "ByteCart",
    detail: "Hindi · COD switched to prepaid link",
    state: "Prepaid confirmed",
    tone: "border-emerald-300 text-emerald-800",
  },
  {
    awb: "DLV100003",
    brand: "ByteCart",
    detail: "English · Angry sentiment (94% risk)",
    state: "Human takeover",
    tone: "border-rose-300 text-rose-700",
  },
];

export default function HomePage() {
  return (
    <div className="min-h-screen bg-white text-zinc-950">
      <header className="border-b border-zinc-200 bg-white">
        <div className="mx-auto flex h-16 max-w-6xl items-center justify-between px-4 sm:px-6">
          <Link href="/" className="flex items-center gap-2.5">
            <div className="flex h-7 w-7 items-center justify-center rounded border border-zinc-950 bg-zinc-950 text-white">
              <ShieldCheck className="h-4 w-4" aria-hidden="true" />
            </div>
            <span className="text-sm font-semibold tracking-tight text-zinc-950">
              Dellivery NDR Rescue
            </span>
          </Link>
          <nav className="flex items-center gap-4">
            <Link
              href="/simulator"
              className="text-sm font-medium text-zinc-600 transition-colors hover:text-zinc-950"
            >
              Simulator
            </Link>
            <Link
              href="/login"
              className="inline-flex h-9 items-center rounded-md border border-blue-600 bg-blue-600 px-3.5 text-sm font-medium text-white transition-colors hover:bg-blue-700"
            >
              Sign in
            </Link>
          </nav>
        </div>
      </header>

      <main className="mx-auto max-w-6xl px-4 sm:px-6">
        {/* Hero framed with thin architectural hairlines */}
        <section className="grid border-x border-b border-zinc-200 lg:grid-cols-12">
          <div className="border-b border-zinc-200 px-6 py-12 sm:px-10 sm:py-16 lg:col-span-6 lg:border-b-0 lg:border-r">
            <h1 className="text-balance text-4xl font-semibold leading-[1.1] tracking-[-0.035em] text-zinc-950 sm:text-5xl">
              Recover failed COD shipments before they become RTO losses.
            </h1>
            <p className="mt-5 max-w-[52ch] text-[15px] leading-relaxed text-zinc-600">
              A guarded AI rescue console for Dellivery operations: fast
              structured intent routing, natural replies in English, Hindi, and
              Tamil, local PII redaction before every AI call, and
              idempotent TMS write-backs with instant human takeover.
            </p>
            <div className="mt-8 flex flex-wrap gap-3">
              <Link
                href="/ops"
                className="inline-flex h-11 items-center gap-2 rounded-md border border-blue-600 bg-blue-600 px-5 text-sm font-medium text-white transition-colors hover:bg-blue-700"
              >
                Open Operations Console
                <ArrowRight className="h-4 w-4" aria-hidden="true" />
              </Link>
              <Link
                href="/simulator"
                className="inline-flex h-11 items-center gap-2 rounded-md border border-zinc-200 bg-white px-5 text-sm font-medium text-zinc-900 transition-colors hover:border-zinc-400 hover:bg-zinc-50"
              >
                <MessageSquareText
                  className="h-4 w-4 text-zinc-700"
                  aria-hidden="true"
                />
                Try Customer Simulator
              </Link>
            </div>
          </div>

          {/* Crisp hairline queue snapshot */}
          <div className="flex flex-col bg-white lg:col-span-6">
            <div className="flex items-center justify-between border-b border-zinc-200 px-5 py-3 text-xs font-medium text-zinc-600">
              <span>Live rescue queue snapshot</span>
              <span className="inline-flex items-center gap-1.5 text-emerald-800">
                <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                PII scrub enforced
              </span>
            </div>
            <div className="divide-y divide-zinc-200 text-xs">
              {SNAPSHOT_ROWS.map((row) => (
                <div
                  key={row.awb}
                  className="flex flex-wrap items-center justify-between gap-3 px-5 py-4 transition-colors hover:bg-zinc-50"
                >
                  <div className="min-w-0">
                    <div className="flex items-center gap-2">
                      <span className="font-mono-data font-semibold text-zinc-950">
                        {row.awb}
                      </span>
                      <span className="text-zinc-500">{row.brand}</span>
                    </div>
                    <p className="mt-1 text-zinc-600">{row.detail}</p>
                  </div>
                  <span
                    className={`inline-flex rounded border bg-white px-2 py-0.5 text-[11px] font-medium ${row.tone}`}
                  >
                    {row.state}
                  </span>
                </div>
              ))}
            </div>
            <div className="mt-auto border-t border-zinc-200 px-5 py-3 text-[11px] text-zinc-500">
              All outbound write-backs require Idempotency-Key and slot validation.
            </div>
          </div>
        </section>

        {/* Safeguards hairline 3-column band */}
        <section
          aria-label="Core safeguards"
          className="grid border-x border-b border-zinc-200 md:grid-cols-3 md:divide-x md:divide-zinc-200"
        >
          <div className="border-b border-zinc-200 p-6 sm:p-8 md:border-b-0">
            <Zap className="h-4 w-4 text-zinc-950" aria-hidden="true" />
            <h2 className="mt-3 text-sm font-semibold text-zinc-950">
              System One probability routing
            </h2>
            <p className="mt-1.5 text-sm leading-relaxed text-zinc-600">
              Evaluates intent, sentiment, customer agreement, and escalation
              risk before deterministic Java rules authorize any action.
            </p>
          </div>
          <div className="border-b border-zinc-200 p-6 sm:p-8 md:border-b-0">
            <Lock className="h-4 w-4 text-zinc-950" aria-hidden="true" />
            <h2 className="mt-3 text-sm font-semibold text-zinc-950">
              Local PII scrub before AI calls
            </h2>
            <p className="mt-1.5 text-sm leading-relaxed text-zinc-600">
              Phones, emails, pincodes, and address lines are masked in Java.
              Address updates use a secure structured card instead of chat text.
            </p>
          </div>
          <div className="p-6 sm:p-8">
            <ShieldCheck className="h-4 w-4 text-zinc-950" aria-hidden="true" />
            <h2 className="mt-3 text-sm font-semibold text-zinc-950">
              Safe TMS write-backs
            </h2>
            <p className="mt-1.5 text-sm leading-relaxed text-zinc-600">
              Instant STOP opt-out, no Sunday slots, today..+3 day validation,
              30 req/min rate limiting, and Idempotency-Key deduplication.
            </p>
          </div>
        </section>
      </main>
    </div>
  );
}
