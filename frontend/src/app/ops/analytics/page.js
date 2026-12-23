"use client";

import { useEffect, useState } from "react";
import OpsShell from "@/components/OpsShell";
import { ErrorBanner, SkeletonBlock } from "@/components/ui";
import { apiFetch, langLabel, prettyEnum } from "@/lib/api";

export default function AnalyticsPage() {
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  async function load() {
    setLoading(true);
    setError("");
    try {
      setData(await apiFetch("/api/ops/analytics/summary"));
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    load();
  }, []);

  return (
    <OpsShell
      title="Analytics & unit economics"
      subtitle="Brand-level RTO trends, NDR reason distribution, language reach, and rescue cost."
    >
      <div className="space-y-6">
        <ErrorBanner message={error} onRetry={load} />

        {loading && !data ? (
          <>
            <SkeletonBlock className="h-24 w-full" />
            <div className="grid gap-6 lg:grid-cols-2">
              <SkeletonBlock className="h-60" />
              <SkeletonBlock className="h-60" />
            </div>
          </>
        ) : (
          data && (
            <>
              <section
                aria-label="Unit economics summary"
                className="grid grid-cols-1 divide-y divide-slate-200 overflow-hidden rounded-xl border border-slate-200 bg-white sm:grid-cols-2 sm:divide-x lg:grid-cols-4 lg:divide-y-0"
              >
                <Stat title="Rescue rate" value={`${data.rescueRatePercent}%`} />
                <Stat
                  title="Median resolution"
                  value={`${data.medianResolutionSeconds}s`}
                />
                <Stat
                  title="Avg cost per rescue"
                  value={`₹${data.estimatedCostPerRescueInr}`}
                />
                <Stat
                  title="Total RTO savings"
                  value={`₹${Number(data.estimatedRtoSavingsInr).toLocaleString("en-IN")}`}
                  accent
                />
              </section>

              <div className="grid gap-6 lg:grid-cols-2">
                <BarPanel
                  title="NDR reason distribution"
                  entries={Object.entries(data.reasonDistribution || {}).map(
                    ([k, v]) => [prettyEnum(k), v]
                  )}
                  total={data.totalNdr}
                  barClass="bg-blue-600"
                />
                <BarPanel
                  title="Language distribution"
                  entries={Object.entries(data.languageDistribution || {}).map(
                    ([k, v]) => [langLabel(k), v]
                  )}
                  total={data.totalNdr}
                  barClass="bg-emerald-600"
                />
              </div>

              <section className="overflow-hidden rounded-xl border border-slate-200 bg-white">
                <div className="border-b border-slate-200 px-5 py-3.5">
                  <h2 className="text-sm font-semibold text-slate-900">
                    Brand-level performance
                  </h2>
                </div>
                <div className="overflow-x-auto">
                  <table className="w-full min-w-[600px] text-left text-[13px]">
                    <thead className="border-b border-slate-200 bg-slate-50 text-[11px] font-semibold uppercase tracking-wide text-slate-500">
                      <tr>
                        <th className="px-5 py-3">Brand</th>
                        <th className="px-5 py-3 text-right">Total NDR</th>
                        <th className="px-5 py-3 text-right">Rescued</th>
                        <th className="px-5 py-3 text-right">RTO confirmed</th>
                        <th className="px-5 py-3">Rescue rate</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100">
                      {(data.brandBreakdown || []).map((row) => (
                        <tr key={row.brand} className="hover:bg-slate-50">
                          <td className="px-5 py-3 font-semibold text-slate-900">
                            {row.brand}
                          </td>
                          <td className="tabular-nums px-5 py-3 text-right text-slate-700">
                            {row.totalNdr}
                          </td>
                          <td className="tabular-nums px-5 py-3 text-right font-medium text-emerald-700">
                            {row.rescued}
                          </td>
                          <td className="tabular-nums px-5 py-3 text-right text-rose-700">
                            {row.rtoConfirmed}
                          </td>
                          <td className="px-5 py-3">
                            <div className="flex items-center gap-3">
                              <div className="h-1.5 w-32 overflow-hidden rounded-full bg-slate-100">
                                <div
                                  className="h-full rounded-full bg-emerald-600"
                                  style={{ width: `${row.rescueRate}%` }}
                                />
                              </div>
                              <span className="tabular-nums text-xs font-medium text-slate-700">
                                {row.rescueRate}%
                              </span>
                            </div>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>
            </>
          )
        )}
      </div>
    </OpsShell>
  );
}

function Stat({ title, value, accent }) {
  return (
    <div className="p-5">
      <p className="text-xs font-medium text-slate-600">{title}</p>
      <p
        className={`tabular-nums mt-1.5 text-2xl font-semibold tracking-tight ${
          accent ? "text-emerald-700" : "text-slate-950"
        }`}
      >
        {value}
      </p>
    </div>
  );
}

function BarPanel({ title, entries, total, barClass }) {
  return (
    <section className="rounded-xl border border-slate-200 bg-white p-5">
      <h2 className="text-sm font-semibold text-slate-900">{title}</h2>
      <div className="mt-4 space-y-3.5">
        {entries.map(([label, count]) => {
          const pct = total ? Math.round((count / total) * 100) : 0;
          return (
            <div key={label}>
              <div className="flex items-baseline justify-between text-xs">
                <span className="font-medium text-slate-800">{label}</span>
                <span className="tabular-nums text-slate-500">
                  {count} ({pct}%)
                </span>
              </div>
              <div className="mt-1.5 h-1.5 overflow-hidden rounded-full bg-slate-100">
                <div
                  className={`h-full rounded-full transition-all duration-200 ${barClass}`}
                  style={{ width: `${pct}%` }}
                />
              </div>
            </div>
          );
        })}
      </div>
    </section>
  );
}
