import Link from "next/link";
import {
  ArrowRight,
  CheckCircle2,
  Lock,
  MessageSquareText,
  ShieldCheck,
  Zap,
} from "lucide-react";

export default function HomePage() {
  return (
    <div className="min-h-screen bg-[#F8FAFC] text-slate-900">
      <header className="border-b border-slate-200 bg-white">
        <div className="mx-auto flex h-16 max-w-6xl items-center justify-between px-4 sm:px-6">
          <div className="flex items-center gap-2.5">
            <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-blue-600 text-white">
              <ShieldCheck className="h-4.5 w-4.5" aria-hidden="true" />
            </div>
            <span className="text-sm font-semibold tracking-tight text-slate-900">
              Dellivery NDR Rescue
            </span>
          </div>
          <nav className="flex items-center gap-3">
            <Link
              href="/simulator"
              className="text-sm font-medium text-slate-600 transition-colors hover:text-slate-900"
            >
              Simulator
            </Link>
            <Link
              href="/login"
              className="inline-flex h-9 items-center rounded-lg bg-blue-600 px-3.5 text-sm font-medium text-white transition-colors hover:bg-blue-700"
            >
              Sign in
            </Link>
          </nav>
        </div>
      </header>

      <main className="mx-auto max-w-6xl px-4 py-14 sm:px-6 lg:py-20">
        <div className="grid items-center gap-12 lg:grid-cols-12">
          <div className="lg:col-span-6">
            <h1 className="text-balance text-4xl font-bold leading-[1.12] tracking-[-0.03em] text-slate-950 sm:text-5xl">
              Recover failed COD shipments before they become RTO losses.
            </h1>
            <p className="mt-5 max-w-[54ch] text-base leading-relaxed text-slate-600">
              A guarded AI rescue console for Dellivery operations: fast
              structured intent routing, natural replies in English, Hindi,
              Hinglish, and Tamil, local PII redaction before every AI call, and
              idempotent TMS write-backs with instant human takeover.
            </p>
            <div className="mt-8 flex flex-wrap gap-3">
              <Link
                href="/ops"
                className="inline-flex h-11 items-center gap-2 rounded-lg bg-blue-600 px-5 text-sm font-semibold text-white transition-colors hover:bg-blue-700"
              >
                Open Operations Console
                <ArrowRight className="h-4 w-4" aria-hidden="true" />
              </Link>
              <Link
                href="/simulator"
                className="inline-flex h-11 items-center gap-2 rounded-lg border border-slate-300 bg-white px-5 text-sm font-semibold text-slate-800 transition-colors hover:bg-slate-50"
              >
                <MessageSquareText
                  className="h-4 w-4 text-blue-600"
                  aria-hidden="true"
                />
                Try Customer Simulator
              </Link>
            </div>
          </div>

          {/* Crisp flat preview of the actual queue workflow */}
          <div className="lg:col-span-6">
            <div className="overflow-hidden rounded-xl border border-slate-200 bg-white">
              <div className="flex items-center justify-between border-b border-slate-200 bg-slate-50 px-4 py-2.5 text-xs font-medium text-slate-600">
                <span>Live rescue queue snapshot</span>
                <span className="inline-flex items-center gap-1.5 text-emerald-700">
                  <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                  PII scrub enforced
                </span>
              </div>
              <div className="divide-y divide-slate-100 text-xs">
                {[
                  {
                    awb: "DLV100004",
                    brand: "KalaWear",
                    detail: "Hinglish · Reschedule tomorrow evening",
                    state: "Reattempt booked",
                    tone: "bg-emerald-50 text-emerald-800 ring-emerald-200",
                  },
                  {
                    awb: "DLV100002",
                    brand: "VedaGlow",
                    detail: "Tamil · Structured address card sent",
                    state: "Collecting details",
                    tone: "bg-amber-50 text-amber-800 ring-amber-200",
                  },
                  {
                    awb: "DLV100005",
                    brand: "ByteCart",
                    detail: "Hindi · COD switched to prepaid link",
                    state: "Prepaid confirmed",
                    tone: "bg-emerald-50 text-emerald-800 ring-emerald-200",
                  },
                  {
                    awb: "DLV100003",
                    brand: "ByteCart",
                    detail: "English · Angry sentiment (94% risk)",
                    state: "Human takeover",
                    tone: "bg-rose-50 text-rose-800 ring-rose-200",
                  },
                ].map((row) => (
                  <div
                    key={row.awb}
                    className="flex flex-wrap items-center justify-between gap-2 px-4 py-3.5"
                  >
                    <div className="min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="font-mono-data font-semibold text-slate-900">
                          {row.awb}
                        </span>
                        <span className="text-slate-500">{row.brand}</span>
                      </div>
                      <p className="mt-0.5 text-slate-600">{row.detail}</p>
                    </div>
                    <span
                      className={`inline-flex rounded-md px-2 py-0.5 text-[11px] font-medium ring-1 ring-inset ${row.tone}`}
                    >
                      {row.state}
                    </span>
                  </div>
                ))}
              </div>
            </div>
          </div>
        </div>

        <section
          aria-label="Core safeguards"
          className="mt-16 grid gap-8 border-t border-slate-200 pt-10 md:grid-cols-3"
        >
          <div>
            <Zap className="h-5 w-5 text-blue-600" aria-hidden="true" />
            <h2 className="mt-3 text-sm font-semibold text-slate-900">
              System One probability routing
            </h2>
            <p className="mt-1.5 text-sm leading-relaxed text-slate-600">
              Evaluates intent, sentiment, customer agreement, and escalation
              risk before deterministic Java rules authorize any action.
            </p>
          </div>
          <div>
            <Lock className="h-5 w-5 text-emerald-600" aria-hidden="true" />
            <h2 className="mt-3 text-sm font-semibold text-slate-900">
              Local PII scrub before AI calls
            </h2>
            <p className="mt-1.5 text-sm leading-relaxed text-slate-600">
              Phones, emails, pincodes, and address lines are masked in Java.
              Address updates use a secure structured card instead of chat text.
            </p>
          </div>
          <div>
            <ShieldCheck className="h-5 w-5 text-orange-600" aria-hidden="true" />
            <h2 className="mt-3 text-sm font-semibold text-slate-900">
              Safe TMS write-backs
            </h2>
            <p className="mt-1.5 text-sm leading-relaxed text-slate-600">
              Instant STOP opt-out, no Sunday slots, today..+3 day validation,
              30 req/min rate limiting, and Idempotency-Key deduplication.
            </p>
          </div>
        </section>
      </main>
    </div>
  );
}
