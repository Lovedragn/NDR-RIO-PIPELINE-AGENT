"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { RefreshCw, Search, X } from "lucide-react";
import OpsShell from "@/components/OpsShell";
import {
  Button,
  EmptyState,
  ErrorBanner,
  SkeletonRows,
  StatusPill,
} from "@/components/ui";
import {
  apiFetch,
  langLabel,
  prettyEnum,
  sentimentColor,
  statusColor,
} from "@/lib/api";

export default function ShipmentsPage() {
  const [rows, setRows] = useState([]);
  const [search, setSearch] = useState("");
  const [brand, setBrand] = useState("");
  const [reason, setReason] = useState("");
  const [status, setStatus] = useState("");
  const [language, setLanguage] = useState("");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  async function load() {
    setLoading(true);
    setError("");
    const params = new URLSearchParams();
    if (search.trim()) params.set("search", search.trim());
    if (brand) params.set("brand", brand);
    if (reason) params.set("reason", reason);
    if (status) params.set("conversationStatus", status);
    if (language) params.set("language", language);

    try {
      const data = await apiFetch(
        `/api/ops/shipments${params.toString() ? `?${params.toString()}` : ""}`
      );
      setRows(data);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [brand, reason, status, language]);

  const hasFilters = Boolean(search || brand || reason || status || language);

  function clearFilters() {
    setSearch("");
    setBrand("");
    setReason("");
    setStatus("");
    setLanguage("");
  }

  return (
    <OpsShell
      title="Shipments queue"
      subtitle="Filter failed COD shipments by brand, NDR reason, conversation state, or language."
      actions={
        <Button variant="secondary" size="sm" onClick={load} disabled={loading}>
          <RefreshCw
            className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`}
            aria-hidden="true"
          />
          Refresh
        </Button>
      }
    >
      <div className="space-y-4">
        <div className="rounded-xl border border-slate-200 bg-white p-3.5">
          <div className="flex flex-wrap items-center gap-2.5">
            <div className="relative min-w-[220px] flex-1">
              <label htmlFor="shipment-search" className="sr-only">
                Search AWB, brand, or customer
              </label>
              <Search
                className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400"
                aria-hidden="true"
              />
              <input
                id="shipment-search"
                type="text"
                placeholder="Search AWB, brand, or customer..."
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                onKeyDown={(e) => e.key === "Enter" && load()}
                className="h-9 w-full rounded-lg border border-slate-300 bg-white pl-9 pr-3 text-xs text-slate-900 placeholder:text-slate-400 focus:border-blue-600 focus:outline-none focus:ring-2 focus:ring-blue-600/15"
              />
            </div>

            <select
              aria-label="Filter by brand"
              value={brand}
              onChange={(e) => setBrand(e.target.value)}
              className="h-9 rounded-lg border border-slate-300 bg-white px-2.5 text-xs text-slate-800 focus:border-blue-600 focus:outline-none focus:ring-2 focus:ring-blue-600/15"
            >
              <option value="">All brands</option>
              <option value="KalaWear">KalaWear</option>
              <option value="VedaGlow">VedaGlow</option>
              <option value="ByteCart">ByteCart</option>
              <option value="HomeNest">HomeNest</option>
            </select>

            <select
              aria-label="Filter by NDR reason"
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              className="h-9 rounded-lg border border-slate-300 bg-white px-2.5 text-xs text-slate-800 focus:border-blue-600 focus:outline-none focus:ring-2 focus:ring-blue-600/15"
            >
              <option value="">All NDR reasons</option>
              <option value="CUSTOMER_UNAVAILABLE">Customer Unavailable</option>
              <option value="ADDRESS_ISSUE">Address Issue</option>
              <option value="CASH_UNAVAILABLE">Cash Unavailable</option>
              <option value="REFUSED_DELIVERY">Refused Delivery</option>
              <option value="ORDER_NOT_RECOGNIZED">Order Not Recognized</option>
              <option value="REQUESTED_RESCHEDULE">Requested Reschedule</option>
              <option value="PHONE_UNREACHABLE">Phone Unreachable</option>
            </select>

            <select
              aria-label="Filter by conversation status"
              value={status}
              onChange={(e) => setStatus(e.target.value)}
              className="h-9 rounded-lg border border-slate-300 bg-white px-2.5 text-xs text-slate-800 focus:border-blue-600 focus:outline-none focus:ring-2 focus:ring-blue-600/15"
            >
              <option value="">All states</option>
              <option value="WAITING_FOR_CUSTOMER">Waiting</option>
              <option value="COLLECTING_DETAILS">Collecting details</option>
              <option value="WAITING_FOR_CONFIRMATION">Awaiting confirm</option>
              <option value="ESCALATED">Escalated</option>
              <option value="RESOLVED">Resolved</option>
              <option value="OPTED_OUT">Opted out</option>
            </select>

            <select
              aria-label="Filter by language"
              value={language}
              onChange={(e) => setLanguage(e.target.value)}
              className="h-9 rounded-lg border border-slate-300 bg-white px-2.5 text-xs text-slate-800 focus:border-blue-600 focus:outline-none focus:ring-2 focus:ring-blue-600/15"
            >
              <option value="">All languages</option>
              <option value="EN">English</option>
              <option value="HI">Hindi</option>
              <option value="HINGLISH">Hinglish</option>
              <option value="TA">Tamil</option>
            </select>

            <Button variant="primary" size="sm" onClick={load}>
              Apply
            </Button>

            {hasFilters && (
              <Button variant="ghost" size="sm" onClick={clearFilters}>
                <X className="h-3.5 w-3.5" aria-hidden="true" />
                Reset
              </Button>
            )}
          </div>
        </div>

        <ErrorBanner message={error} onRetry={load} />

        <div className="overflow-hidden rounded-xl border border-slate-200 bg-white">
          <div className="overflow-x-auto">
            <table className="w-full min-w-[900px] text-left text-[13px]">
              <thead className="border-b border-slate-200 bg-slate-50 text-[11px] font-semibold uppercase tracking-wide text-slate-500">
                <tr>
                  <th className="px-4 py-3">AWB / Customer</th>
                  <th className="px-4 py-3">Brand</th>
                  <th className="px-4 py-3">NDR reason</th>
                  <th className="px-4 py-3">Language</th>
                  <th className="px-4 py-3">Sentiment</th>
                  <th className="px-4 py-3">State</th>
                  <th className="px-4 py-3">Shipment</th>
                  <th className="px-4 py-3 text-right">COD</th>
                  <th className="px-4 py-3 text-right">Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {loading ? (
                  <SkeletonRows rows={6} cols={9} />
                ) : rows.length === 0 ? (
                  <tr>
                    <td colSpan={9} className="p-6">
                      <EmptyState
                        title="No matching shipments"
                        description="Adjust or clear your filters to see all NDR rescue threads."
                        action={
                          hasFilters && (
                            <Button size="sm" variant="secondary" onClick={clearFilters}>
                              Clear filters
                            </Button>
                          )
                        }
                      />
                    </td>
                  </tr>
                ) : (
                  rows.map((r) => (
                    <tr
                      key={r.conversationId}
                      className="transition-colors hover:bg-slate-50"
                    >
                      <td className="px-4 py-3">
                        <div className="font-mono-data font-semibold text-slate-900">
                          {r.awb}
                        </div>
                        <div className="text-xs text-slate-500">
                          {r.customerName} · {r.city} ({r.pincode})
                        </div>
                      </td>
                      <td className="px-4 py-3 font-medium text-slate-800">
                        {r.brand}
                      </td>
                      <td className="px-4 py-3 text-slate-600">
                        {prettyEnum(r.reasonCode)}
                      </td>
                      <td className="px-4 py-3 text-slate-600">
                        {langLabel(r.language)}
                      </td>
                      <td className="px-4 py-3">
                        {r.lastSentiment ? (
                          <StatusPill className={sentimentColor(r.lastSentiment)}>
                            {prettyEnum(r.lastSentiment)}
                          </StatusPill>
                        ) : (
                          <span className="text-slate-400">—</span>
                        )}
                      </td>
                      <td className="px-4 py-3">
                        <StatusPill className={statusColor(r.conversationStatus)}>
                          {prettyEnum(r.conversationStatus)}
                        </StatusPill>
                      </td>
                      <td className="px-4 py-3 text-slate-600">
                        {prettyEnum(r.shipmentStatus)}
                      </td>
                      <td className="tabular-nums px-4 py-3 text-right font-medium text-slate-900">
                        ₹{Number(r.codAmount).toLocaleString("en-IN")}
                      </td>
                      <td className="px-4 py-3 text-right">
                        <Link
                          href={`/ops/conversations/${r.conversationId}`}
                          className="inline-flex h-7 items-center rounded-md border border-slate-300 bg-white px-2.5 text-xs font-medium text-slate-800 transition-colors hover:border-blue-600 hover:text-blue-700"
                        >
                          Open
                        </Link>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </OpsShell>
  );
}
