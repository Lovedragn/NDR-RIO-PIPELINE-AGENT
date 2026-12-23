"use client";

import { useEffect, useState } from "react";
import OpsShell from "@/components/OpsShell";
import { BrandRescueChart, DistributionBarChart } from "@/components/Charts";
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

  const reasonChartData = data
    ? Object.entries(data.reasonDistribution || {}).map(([k, v]) => ({
        name: prettyEnum(k),
        count: v,
        pct: data.totalNdr ? Math.round((v / data.totalNdr) * 100) : 0,
      }))
    : [];

  const languageChartData = data
    ? Object.entries(data.languageDistribution || {}).map(([k, v]) => ({
        name: langLabel(k),
        count: v,
        pct: data.totalNdr ? Math.round((v / data.totalNdr) * 100) : 0,
      }))
    : [];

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
                className="grid grid-cols-1 divide-y divide-zinc-200 overflow-hidden rounded-md border border-zinc-200 bg-white sm:grid-cols-2 sm:divide-x lg:grid-cols-4 lg:divide-y-0"
              >
                <Stat title="Rescue rate" value={`${data.rescueRatePercent}%`} tone="text-blue-700" />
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
                  tone="text-emerald-700"
                />
              </section>

              <div className="grid gap-6 lg:grid-cols-2">
                <section className="rounded-md border border-zinc-200 bg-white p-5">
                  <h2 className="text-sm font-semibold text-zinc-950">
                    NDR reason distribution
                  </h2>
                  <p className="mt-0.5 text-xs text-zinc-500">
                    Count of failed COD shipments by failure category
                  </p>
                  <div className="mt-4">
                    <DistributionBarChart data={reasonChartData} barColor="#2563eb" />
                  </div>
                </section>

                <section className="rounded-md border border-zinc-200 bg-white p-5">
                  <h2 className="text-sm font-semibold text-zinc-950">
                    Language distribution
                  </h2>
                  <p className="mt-0.5 text-xs text-zinc-500">
                    Preferred script across active and resolved threads
                  </p>
                  <div className="mt-4">
                    <DistributionBarChart data={languageChartData} barColor="#059669" />
                  </div>
                </section>
              </div>

              <section className="rounded-md border border-zinc-200 bg-white p-5">
                <h2 className="text-sm font-semibold text-zinc-950">
                  Brand NDR vs rescue volume
                </h2>
                <p className="mt-0.5 text-xs text-zinc-500">
                  Side-by-side comparison of total NDR, rescued shipments, and confirmed RTO
                </p>
                <div className="mt-4">
                  <BrandRescueChart rows={data.brandBreakdown || []} />
                </div>
              </section>

              <section className="overflow-hidden rounded-md border border-zinc-200 bg-white">
                <div className="border-b border-zinc-200 px-5 py-3.5">
                  <h2 className="text-sm font-semibold text-zinc-950">
                    Brand-level performance
                  </h2>
                </div>
                <div className="overflow-x-auto">
                  <table className="w-full min-w-[600px] text-left text-[13px]">
                    <thead className="border-b border-zinc-200 bg-white text-[11px] font-medium uppercase tracking-wider text-zinc-500">
                      <tr>
                        <th className="px-5 py-3">Brand</th>
                        <th className="px-5 py-3 text-right">Total NDR</th>
                        <th className="px-5 py-3 text-right">Rescued</th>
                        <th className="px-5 py-3 text-right">RTO confirmed</th>
                        <th className="px-5 py-3">Rescue rate</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-zinc-200">
                      {(data.brandBreakdown || []).map((row) => (
                        <tr key={row.brand} className="hover:bg-zinc-50">
                          <td className="px-5 py-3 font-medium text-zinc-950">
                            {row.brand}
                          </td>
                          <td className="tabular-nums px-5 py-3 text-right text-zinc-700">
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
                              <div className="h-1.5 w-32 overflow-hidden bg-zinc-100">
                                <div
                                  className="h-full bg-emerald-600"
                                  style={{ width: `${row.rescueRate}%` }}
                                />
                              </div>
                              <span className="tabular-nums text-xs font-medium text-zinc-700">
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

function Stat({ title, value, tone = "text-zinc-950" }) {
  return (
    <div className="p-5">
      <p className="text-xs font-medium text-zinc-500">{title}</p>
      <p className={`tabular-nums mt-1.5 text-2xl font-semibold tracking-tight ${tone}`}>
        {value}
      </p>
    </div>
  );
}
