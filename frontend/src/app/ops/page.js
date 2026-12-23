"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import {
  ArrowUpRight,
  CheckCircle2,
  RefreshCw,
  ShieldAlert,
} from "lucide-react";
import OpsShell from "@/components/OpsShell";
import {
  Button,
  EmptyState,
  ErrorBanner,
  SkeletonBlock,
  StatusPill,
} from "@/components/ui";
import { apiFetch, langLabel, prettyEnum, statusColor } from "@/lib/api";

export default function OpsOverviewPage() {
  const [analytics, setAnalytics] = useState(null);
  const [shipments, setShipments] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [syncing, setSyncing] = useState(false);

  async function load() {
    try {
      setError("");
      setLoading(true);
      const [a, s] = await Promise.all([
        apiFetch("/api/ops/analytics/summary"),
        apiFetch("/api/ops/shipments"),
      ]);
      setAnalytics(a);
      setShipments(s);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    load();
  }, []);

  async function handleSync() {
    setSyncing(true);
    setError("");
    try {
      await apiFetch("/api/ops/shipments/sync-tms", { method: "POST" });
      await load();
    } catch (err) {
      setError(err.message);
    } finally {
      setSyncing(false);
    }
  }

  const escalated = shipments.filter((s) => s.conversationStatus === "ESCALATED");

  return (
    <OpsShell
      title="Operations Overview"
      subtitle="COD rescue performance, active escalations, and language reach."
      actions={
        <>
          <Button variant="secondary" size="sm" onClick={handleSync} disabled={syncing}>
            <RefreshCw
              className={`h-3.5 w-3.5 ${syncing ? "animate-spin" : ""}`}
              aria-hidden="true"
            />
            {syncing ? "Syncing..." : "Sync TMS feed"}
          </Button>
          <Link
            href="/simulator"
            className="inline-flex h-8 items-center gap-1.5 rounded-lg bg-blue-600 px-3 text-xs font-medium text-white transition-colors hover:bg-blue-700"
          >
            Launch Simulator
            <ArrowUpRight className="h-3.5 w-3.5" aria-hidden="true" />
          </Link>
        </>
      }
    >
      <div className="space-y-6">
        <ErrorBanner message={error} onRetry={load} />

        {loading && !analytics ? (
          <>
            <SkeletonBlock className="h-28 w-full" />
            <div className="grid gap-6 lg:grid-cols-3">
              <SkeletonBlock className="h-64 lg:col-span-2" />
              <SkeletonBlock className="h-64" />
            </div>
          </>
        ) : (
          analytics && (
            <>
              {/* Hairline-divided KPI strip (Operate precision — no boxed icon sprawl) */}
              <section
                aria-label="Key rescue metrics"
                className="grid grid-cols-1 divide-y divide-slate-200 overflow-hidden rounded-xl border border-slate-200 bg-white sm:grid-cols-2 sm:divide-x lg:grid-cols-4 lg:divide-y-0"
              >
                <StripStat
                  label="Total NDR shipments"
                  value={analytics.totalNdr}
                  detail={`${analytics.customersContacted} contacted · ${analytics.customersReached} reached`}
                />
                <StripStat
                  label="Rescued shipments"
                  value={analytics.rescuedShipments}
                  detail={`${analytics.rescueRatePercent}% rescue rate`}
                  tone="text-emerald-700"
                />
                <StripStat
                  label="Estimated RTO savings"
                  value={`₹${Number(analytics.estimatedRtoSavingsInr).toLocaleString("en-IN")}`}
                  detail={`₹${analytics.estimatedCostPerRescueInr} avg cost per rescue`}
                />
                <StripStat
                  label="Escalated to human"
                  value={analytics.escalatedConversations}
                  detail={`${analytics.rtoConfirmations} RTO · ${analytics.optedOutConversations} opted out`}
                  tone={analytics.escalatedConversations > 0 ? "text-orange-600" : "text-slate-900"}
                />
              </section>

              <div className="grid gap-6 lg:grid-cols-3">
                <section className="overflow-hidden rounded-xl border border-slate-200 bg-white lg:col-span-2">
                  <div className="flex items-center justify-between border-b border-slate-200 px-5 py-3.5">
                    <h2 className="text-sm font-semibold text-slate-900">
                      Priority escalation queue
                    </h2>
                    <Link
                      href="/ops/shipments?status=ESCALATED"
                      className="text-xs font-medium text-blue-600 hover:underline"
                    >
                      View all shipments
                    </Link>
                  </div>

                  {escalated.length === 0 ? (
                    <div className="p-6">
                      <div className="flex items-center gap-2.5 rounded-lg bg-emerald-50 px-4 py-3 text-xs font-medium text-emerald-800 ring-1 ring-inset ring-emerald-200">
                        <CheckCircle2 className="h-4 w-4 shrink-0" aria-hidden="true" />
                        Queue clear — no conversations waiting for human takeover.
                      </div>
                    </div>
                  ) : (
                    <div className="divide-y divide-slate-100">
                      {escalated.map((item) => (
                        <div
                          key={item.conversationId}
                          className="flex flex-wrap items-center justify-between gap-4 px-5 py-4 transition-colors hover:bg-slate-50"
                        >
                          <div className="min-w-0">
                            <div className="flex flex-wrap items-center gap-2">
                              <ShieldAlert
                                className="h-4 w-4 shrink-0 text-rose-600"
                                aria-hidden="true"
                              />
                              <span className="font-mono-data text-sm font-semibold text-slate-900">
                                {item.awb}
                              </span>
                              <span className="text-xs text-slate-500">
                                {item.brand}
                              </span>
                              <StatusPill className="bg-slate-100 text-slate-700 ring-slate-200">
                                {langLabel(item.language)}
                              </StatusPill>
                            </div>
                            <p className="mt-1 text-xs text-slate-600">
                              {item.customerName} · {prettyEnum(item.reasonCode)} · Sentiment:{" "}
                              <span className="font-semibold text-rose-700">
                                {item.lastSentiment || "Unknown"}
                              </span>
                            </p>
                          </div>
                          <Link
                            href={`/ops/conversations/${item.conversationId}`}
                            className="inline-flex h-8 items-center rounded-lg bg-orange-600 px-3 text-xs font-medium text-white transition-colors hover:bg-orange-700"
                          >
                            Take over
                          </Link>
                        </div>
                      ))}
                    </div>
                  )}
                </section>

                <section className="rounded-xl border border-slate-200 bg-white p-5">
                  <h2 className="text-sm font-semibold text-slate-900">
                    Language distribution
                  </h2>
                  <p className="mt-0.5 text-xs text-slate-500">
                    Preferred script across active and resolved threads
                  </p>
                  <div className="mt-5 space-y-4">
                    {Object.entries(analytics.languageDistribution || {}).map(
                      ([code, count]) => {
                        const pct = analytics.totalNdr
                          ? Math.round((count / analytics.totalNdr) * 100)
                          : 0;
                        return (
                          <div key={code}>
                            <div className="flex items-baseline justify-between text-xs">
                              <span className="font-medium text-slate-800">
                                {langLabel(code)}
                              </span>
                              <span className="tabular-nums text-slate-500">
                                {count} ({pct}%)
                              </span>
                            </div>
                            <div className="mt-1.5 h-1.5 overflow-hidden rounded-full bg-slate-100">
                              <div
                                className="h-full rounded-full bg-blue-600 transition-all duration-200"
                                style={{ width: `${pct}%` }}
                              />
                            </div>
                          </div>
                        );
                      }
                    )}
                  </div>
                </section>
              </div>

              <section className="overflow-hidden rounded-xl border border-slate-200 bg-white">
                <div className="flex items-center justify-between border-b border-slate-200 px-5 py-3.5">
                  <h2 className="text-sm font-semibold text-slate-900">
                    Recent NDR conversations
                  </h2>
                  <Link
                    href="/ops/shipments"
                    className="text-xs font-medium text-blue-600 hover:underline"
                  >
                    Open full queue
                  </Link>
                </div>

                {shipments.length === 0 ? (
                  <div className="p-6">
                    <EmptyState
                      title="No NDR shipments yet"
                      description="Sync from the TMS feed or send a webhook event to populate the rescue queue."
                    />
                  </div>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full text-left text-[13px]">
                      <thead className="border-b border-slate-200 bg-slate-50 text-[11px] font-semibold uppercase tracking-wide text-slate-500">
                        <tr>
                          <th className="px-5 py-3">AWB</th>
                          <th className="px-5 py-3">Brand</th>
                          <th className="px-5 py-3">Reason</th>
                          <th className="px-5 py-3">Language</th>
                          <th className="px-5 py-3">Status</th>
                          <th className="px-5 py-3 text-right">COD value</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100">
                        {shipments.slice(0, 6).map((item) => (
                          <tr
                            key={item.conversationId}
                            className="transition-colors hover:bg-slate-50"
                          >
                            <td className="px-5 py-3">
                              <Link
                                href={`/ops/conversations/${item.conversationId}`}
                                className="font-mono-data font-semibold text-blue-700 hover:underline"
                              >
                                {item.awb}
                              </Link>
                            </td>
                            <td className="px-5 py-3 text-slate-800">
                              {item.brand}
                            </td>
                            <td className="px-5 py-3 text-slate-600">
                              {prettyEnum(item.reasonCode)}
                            </td>
                            <td className="px-5 py-3 text-slate-600">
                              {langLabel(item.language)}
                            </td>
                            <td className="px-5 py-3">
                              <StatusPill className={statusColor(item.conversationStatus)}>
                                {prettyEnum(item.conversationStatus)}
                              </StatusPill>
                            </td>
                            <td className="tabular-nums px-5 py-3 text-right font-medium text-slate-900">
                              ₹{Number(item.codAmount).toLocaleString("en-IN")}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </section>
            </>
          )
        )}
      </div>
    </OpsShell>
  );
}

function StripStat({ label, value, detail, tone = "text-slate-950" }) {
  return (
    <div className="p-5">
      <p className="text-xs font-medium text-slate-600">{label}</p>
      <p className={`tabular-nums mt-1.5 text-2xl font-semibold tracking-tight ${tone}`}>
        {value}
      </p>
      <p className="mt-1 text-xs text-slate-500">{detail}</p>
    </div>
  );
}
