"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import Link from "next/link";
import {
  CheckCircle2,
  Hand,
  MessageSquareText,
  Play,
  Send,
  ShieldCheck,
} from "lucide-react";
import OpsShell from "@/components/OpsShell";
import {
  Button,
  ErrorBanner,
  SkeletonBlock,
  StatusPill,
} from "@/components/ui";
import {
  apiFetch,
  langLabel,
  prettyEnum,
  sentimentColor,
  statusColor,
} from "@/lib/api";

export default function ConversationDetailPage() {
  const { id } = useParams();
  const [detail, setDetail] = useState(null);
  const [loading, setLoading] = useState(true);
  const [reply, setReply] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function load() {
    setLoading(true);
    setError("");
    try {
      const data = await apiFetch(`/api/ops/conversations/${id}`);
      setDetail(data);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    if (id) load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  async function runAction(path, body = null) {
    setBusy(true);
    setError("");
    try {
      const data = await apiFetch(path, {
        method: "POST",
        ...(body ? { body: JSON.stringify(body) } : {}),
      });
      setDetail(data);
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  async function sendManualReply(e) {
    e.preventDefault();
    if (!reply.trim()) return;
    await runAction(`/api/ops/conversations/${id}/human-reply`, {
      message: reply.trim(),
    });
    setReply("");
  }

  return (
    <OpsShell
      title={
        detail ? `${detail.shipment.awb} · ${detail.shipment.brand}` : "Conversation"
      }
      subtitle={
        detail
          ? `${detail.conversationCode} · ${detail.shipment.customerName} · ${prettyEnum(
              detail.shipment.reasonCode
            )}`
          : "Loading conversation thread..."
      }
      actions={
        detail && (
          <>
            <Link
              href={`/simulator?conversationId=${detail.id}`}
              className="inline-flex h-8 items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 text-xs font-medium text-slate-800 transition-colors hover:bg-slate-50"
            >
              <MessageSquareText className="h-3.5 w-3.5 text-blue-600" aria-hidden="true" />
              Open in simulator
            </Link>
            {!detail.aiPaused && detail.status !== "OPTED_OUT" ? (
              <Button
                variant="danger"
                size="sm"
                disabled={busy}
                onClick={() => runAction(`/api/ops/conversations/${id}/takeover`)}
              >
                <Hand className="h-3.5 w-3.5" aria-hidden="true" />
                Human takeover
              </Button>
            ) : detail.status !== "OPTED_OUT" ? (
              <Button
                variant="primary"
                size="sm"
                disabled={busy}
                onClick={() => runAction(`/api/ops/conversations/${id}/resume-ai`)}
              >
                <Play className="h-3.5 w-3.5" aria-hidden="true" />
                Resume AI
              </Button>
            ) : null}
            {detail.status !== "RESOLVED" && detail.status !== "OPTED_OUT" && (
              <Button
                variant="success"
                size="sm"
                disabled={busy}
                onClick={() =>
                  runAction(`/api/ops/conversations/${id}/resolve`, {
                    outcome: "HUMAN_RESCUED",
                    rescued: true,
                  })
                }
              >
                <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                Mark rescued
              </Button>
            )}
          </>
        )
      }
    >
      <div className="space-y-4">
        <ErrorBanner message={error} onRetry={load} />

        {loading && !detail ? (
          <div className="grid gap-6 lg:grid-cols-12">
            <SkeletonBlock className="h-[540px] lg:col-span-7" />
            <div className="space-y-4 lg:col-span-5">
              <SkeletonBlock className="h-44" />
              <SkeletonBlock className="h-44" />
              <SkeletonBlock className="h-44" />
            </div>
          </div>
        ) : (
          detail && (
            <div className="grid gap-6 lg:grid-cols-12">
              {/* Message Thread */}
              <section
                aria-label="Conversation transcript"
                className="flex flex-col overflow-hidden rounded-xl border border-slate-200 bg-white lg:col-span-7"
              >
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 bg-slate-50 px-5 py-3">
                  <div className="flex flex-wrap items-center gap-2">
                    <StatusPill className={statusColor(detail.status)}>
                      {prettyEnum(detail.status)}
                    </StatusPill>
                    <StatusPill className="bg-white text-slate-700 ring-slate-200">
                      {langLabel(detail.language)}
                    </StatusPill>
                    {detail.aiPaused && (
                      <StatusPill className="bg-amber-50 text-amber-800 ring-amber-200">
                        AI paused
                      </StatusPill>
                    )}
                  </div>
                  <span className="tabular-nums text-xs text-slate-500">
                    Reminders sent: {detail.remindersSent}
                  </span>
                </div>

                <div
                  className="flex-1 space-y-3 overflow-y-auto p-5"
                  style={{ maxHeight: "520px", minHeight: "340px" }}
                >
                  {detail.messages.map((m) => {
                    const isCustomer = m.sender === "CUSTOMER";
                    const isSystem = m.sender === "SYSTEM";
                    const isHuman = m.sender === "HUMAN_AGENT";
                    return (
                      <div
                        key={m.id}
                        className={`flex ${
                          isSystem
                            ? "justify-center"
                            : isCustomer
                            ? "justify-start"
                            : "justify-end"
                        }`}
                      >
                        <div
                          className={`max-w-[82%] rounded-xl px-4 py-2.5 text-[13px] leading-relaxed ${
                            isSystem
                              ? "border border-slate-200 bg-slate-50 text-xs text-slate-600"
                              : isCustomer
                              ? "border border-slate-200 bg-slate-100 text-slate-900"
                              : isHuman
                              ? "bg-orange-600 text-white"
                              : "bg-blue-600 text-white"
                          }`}
                        >
                          <div
                            className={`mb-1 flex flex-wrap items-center gap-2 text-[11px] font-medium ${
                              isSystem || isCustomer ? "text-slate-500" : "text-white/85"
                            }`}
                          >
                            <span>{prettyEnum(m.sender)}</span>
                            {m.piiMasked && (
                              <span
                                className={`inline-flex items-center gap-1 rounded px-1.5 py-0.5 text-[10px] font-semibold ${
                                  isCustomer
                                    ? "bg-emerald-100 text-emerald-800"
                                    : "bg-white/20 text-white"
                                }`}
                              >
                                <ShieldCheck className="h-3 w-3" aria-hidden="true" />
                                Scrubbed: {m.piiCategoriesRedacted}
                              </span>
                            )}
                          </div>
                          <p>{m.content}</p>
                        </div>
                      </div>
                    );
                  })}
                </div>

                <form
                  onSubmit={sendManualReply}
                  className="flex gap-2 border-t border-slate-200 bg-slate-50/60 p-4"
                >
                  <label htmlFor="manual-reply" className="sr-only">
                    Manual reply
                  </label>
                  <input
                    id="manual-reply"
                    type="text"
                    disabled={detail.status === "OPTED_OUT"}
                    placeholder={
                      detail.status === "OPTED_OUT"
                        ? "Customer opted out — outbound messages permanently blocked."
                        : "Send manual ops agent reply (pauses AI automatically)..."
                    }
                    value={reply}
                    onChange={(e) => setReply(e.target.value)}
                    className="h-10 flex-1 rounded-lg border border-slate-300 bg-white px-3 text-sm text-slate-900 placeholder:text-slate-400 focus:border-blue-600 focus:outline-none focus:ring-2 focus:ring-blue-600/15 disabled:bg-slate-100 disabled:text-slate-500"
                  />
                  <Button
                    type="submit"
                    variant="primary"
                    size="md"
                    disabled={busy || !reply.trim() || detail.status === "OPTED_OUT"}
                    className="h-10 px-4"
                  >
                    <Send className="h-3.5 w-3.5" aria-hidden="true" />
                    Send
                  </Button>
                </form>
              </section>

              {/* Inspector panels */}
              <div className="space-y-5 lg:col-span-5">
                <section className="rounded-xl border border-slate-200 bg-white p-5">
                  <h2 className="text-sm font-semibold text-slate-900">
                    System One classification
                  </h2>
                  <div className="mt-3 grid grid-cols-2 gap-3 text-xs">
                    <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                      <p className="text-slate-500">Intent</p>
                      <p className="mt-1 font-semibold text-slate-900">
                        {detail.currentIntent ? prettyEnum(detail.currentIntent) : "—"}
                      </p>
                      {detail.lastIntentConfidence != null && (
                        <p className="tabular-nums mt-0.5 text-[11px] font-medium text-blue-700">
                          {Math.round(detail.lastIntentConfidence * 100)}% confidence
                        </p>
                      )}
                    </div>
                    <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                      <p className="text-slate-500">Sentiment</p>
                      <div className="mt-1.5">
                        {detail.lastSentiment ? (
                          <StatusPill className={sentimentColor(detail.lastSentiment)}>
                            {prettyEnum(detail.lastSentiment)}
                          </StatusPill>
                        ) : (
                          <span className="font-semibold text-slate-700">—</span>
                        )}
                      </div>
                    </div>
                  </div>
                  <div className="mt-4">
                    <div className="flex justify-between text-xs">
                      <span className="text-slate-600">Escalation risk score</span>
                      <span className="tabular-nums font-semibold text-slate-900">
                        {detail.lastEscalationScore != null
                          ? `${Math.round(detail.lastEscalationScore * 100)}%`
                          : "—"}
                      </span>
                    </div>
                    <div className="mt-1.5 h-2 overflow-hidden rounded-full bg-slate-100">
                      <div
                        className={`h-full rounded-full transition-all duration-200 ${
                          (detail.lastEscalationScore || 0) >= 0.7
                            ? "bg-rose-600"
                            : (detail.lastEscalationScore || 0) >= 0.4
                            ? "bg-amber-500"
                            : "bg-emerald-600"
                        }`}
                        style={{
                          width: `${Math.min(
                            100,
                            Math.round((detail.lastEscalationScore || 0) * 100)
                          )}%`,
                        }}
                      />
                    </div>
                    <p className="mt-2 text-[11px] text-slate-500">
                      Classifier source:{" "}
                      <span className="font-medium text-slate-700">
                        {detail.lastDecisionSource || "None yet"}
                      </span>
                    </p>
                  </div>
                </section>

                <section className="rounded-xl border border-slate-200 bg-white p-5">
                  <h2 className="text-sm font-semibold text-slate-900">
                    Shipment details
                  </h2>
                  <dl className="mt-3 grid grid-cols-2 gap-x-4 gap-y-3 text-xs">
                    <Info label="AWB" value={detail.shipment.awb} mono />
                    <Info label="NDR ID" value={detail.shipment.ndrId} mono />
                    <Info label="Payment mode" value={detail.shipment.paymentMode} />
                    <Info label="COD amount" value={`₹${detail.shipment.codAmount}`} mono />
                    <Info
                      label="Phone (masked)"
                      value={detail.shipment.customerPhoneMasked}
                      mono
                    />
                    <Info
                      label="Location"
                      value={`${detail.shipment.city} (${detail.shipment.pincode})`}
                    />
                    <Info
                      label="Shipment status"
                      value={prettyEnum(detail.shipment.shipmentStatus)}
                    />
                    <Info
                      label="Scheduled slot"
                      value={
                        detail.shipment.scheduledDate
                          ? `${detail.shipment.scheduledDate} (${detail.shipment.scheduledSlot})`
                          : "—"
                      }
                    />
                  </dl>
                  {detail.shipment.localAddressSummary && (
                    <p className="mt-3 rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-xs text-emerald-800">
                      {detail.shipment.localAddressSummary}
                    </p>
                  )}
                </section>

                <section className="rounded-xl border border-slate-200 bg-white p-5">
                  <h2 className="text-sm font-semibold text-slate-900">
                    Audit timeline
                  </h2>
                  <ol className="mt-3 max-h-60 space-y-3 overflow-y-auto pr-1">
                    {detail.timeline.map((ev) => (
                      <li
                        key={ev.id}
                        className="relative border-l border-slate-200 pl-4 text-xs"
                      >
                        <span className="absolute -left-[4.5px] top-1.5 h-2 w-2 rounded-full bg-blue-600 ring-2 ring-white" />
                        <p className="font-semibold text-slate-900">
                          {prettyEnum(ev.eventType)}
                        </p>
                        <p className="mt-0.5 text-slate-600">{ev.description}</p>
                      </li>
                    ))}
                  </ol>
                </section>
              </div>
            </div>
          )
        )}
      </div>
    </OpsShell>
  );
}

function Info({ label, value, mono }) {
  return (
    <div>
      <dt className="text-[11px] text-slate-500">{label}</dt>
      <dd
        className={`mt-0.5 font-medium text-slate-900 ${
          mono ? "font-mono-data" : ""
        }`}
      >
        {value || "—"}
      </dd>
    </div>
  );
}
