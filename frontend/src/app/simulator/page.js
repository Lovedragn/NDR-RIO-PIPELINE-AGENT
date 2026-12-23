"use client";

import { Suspense, useEffect, useState } from "react";
import { useSearchParams } from "next/navigation";
import Link from "next/link";
import {
  ArrowLeft,
  MapPin,
  RotateCcw,
  Send,
  ShieldCheck,
  Sparkles,
} from "lucide-react";
import { ErrorBanner, StatusPill } from "@/components/ui";
import { apiFetch, langLabel, prettyEnum, statusColor } from "@/lib/api";

const QUICK_SCENARIOS = [
  { label: "Accept tomorrow eve", text: "Yes, tomorrow evening works fine" },
  { label: "Hinglish reschedule", text: "Kal shaam bhej do please" },
  {
    label: "Address + PII test",
    text: "My address is wrong, Flat 302 Shanti Apartments near SBI ATM 560034 call 9876543210",
  },
  {
    label: "Switch to prepaid",
    text: "I don't have cash right now, can I pay online?",
  },
  { label: "Tamil prepaid", text: "பணம் இல்லை, ஆன்லைன் கட்டணம் செலுத்தலாமா?" },
  { label: "Refuse order", text: "I don't want this product anymore, cancel it" },
  {
    label: "Angry escalation",
    text: "I have called you ten times! Why haven't you delivered?",
  },
  { label: "STOP opt-out", text: "STOP" },
];

function SimulatorContent() {
  const searchParams = useSearchParams();
  const initialId = searchParams.get("conversationId");

  const [threads, setThreads] = useState([]);
  const [selectedId, setSelectedId] = useState(initialId || "");
  const [detail, setDetail] = useState(null);
  const [language, setLanguage] = useState("en");
  const [draft, setDraft] = useState("");
  const [error, setError] = useState("");
  const [sending, setSending] = useState(false);

  const [address, setAddress] = useState({
    houseNo: "",
    street: "",
    landmark: "",
    city: "",
    pincode: "",
  });

  async function loadThreads() {
    const list = await apiFetch(
      "/api/simulator/conversations",
      {},
      { auth: false }
    );
    setThreads(list);
    if (!selectedId && list.length > 0) {
      setSelectedId(String(list[0].id));
    }
  }

  async function loadThread(id) {
    if (!id) return;
    try {
      setError("");
      const data = await apiFetch(
        `/api/simulator/conversations/${id}`,
        {},
        { auth: false }
      );
      setDetail(data);
      setLanguage(data.language || "en");
    } catch (err) {
      setError(err.message);
    }
  }

  useEffect(() => {
    loadThreads().catch((e) => setError(e.message));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (selectedId) loadThread(selectedId);
  }, [selectedId]);

  async function sendMessage(text) {
    if (!selectedId || !text.trim()) return;
    setSending(true);
    setError("");
    try {
      const data = await apiFetch(
        `/api/simulator/conversations/${selectedId}/message`,
        {
          method: "POST",
          body: JSON.stringify({ message: text.trim(), language }),
        },
        { auth: false }
      );
      setDetail(data);
      setDraft("");
      loadThreads();
    } catch (err) {
      setError(err.message);
    } finally {
      setSending(false);
    }
  }

  async function startOutreach() {
    if (!selectedId) return;
    setSending(true);
    setError("");
    try {
      const data = await apiFetch(
        `/api/simulator/conversations/${selectedId}/start?language=${language}`,
        { method: "POST" },
        { auth: false }
      );
      setDetail(data);
    } catch (err) {
      setError(err.message);
    } finally {
      setSending(false);
    }
  }

  async function submitAddress(e) {
    e.preventDefault();
    setSending(true);
    setError("");
    try {
      const data = await apiFetch(
        `/api/simulator/conversations/${selectedId}/address`,
        {
          method: "POST",
          body: JSON.stringify(address),
        },
        { auth: false }
      );
      setDetail(data);
      setAddress({
        houseNo: "",
        street: "",
        landmark: "",
        city: "",
        pincode: "",
      });
      loadThreads();
    } catch (err) {
      setError(err.message);
    } finally {
      setSending(false);
    }
  }

  return (
    <div className="min-h-screen bg-[#F8FAFC]">
      <header className="sticky top-0 z-10 border-b border-slate-200 bg-white px-4 py-3 sm:px-6">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-3">
            <Link
              href="/ops"
              className="inline-flex h-8 items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 text-xs font-medium text-slate-800 transition-colors hover:bg-slate-50"
            >
              <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />
              Ops console
            </Link>
            <div>
              <h1 className="text-sm font-semibold text-slate-900">
                WhatsApp Customer Simulator
              </h1>
              <p className="text-[11px] text-slate-500">
                Local PII scrub active before every AI call
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            <label htmlFor="sim-language" className="sr-only">
              Preferred language
            </label>
            <select
              id="sim-language"
              value={language}
              onChange={(e) => setLanguage(e.target.value)}
              className="h-8 rounded-lg border border-slate-300 bg-white px-2.5 text-xs font-medium text-slate-800 focus:border-blue-600 focus:outline-none focus:ring-2 focus:ring-blue-600/15"
            >
              <option value="en">English</option>
              <option value="hi">हिन्दी (Hindi)</option>
              <option value="hinglish">Hinglish</option>
              <option value="ta">தமிழ் (Tamil)</option>
            </select>
            {detail && (
              <Link
                href={`/ops/conversations/${detail.id}`}
                className="inline-flex h-8 items-center rounded-lg bg-blue-600 px-3 text-xs font-medium text-white transition-colors hover:bg-blue-700"
              >
                Inspect in Ops
              </Link>
            )}
          </div>
        </div>
      </header>

      <main className="mx-auto grid max-w-6xl gap-5 px-4 py-6 sm:px-6 lg:grid-cols-12">
        {/* Mobile thread picker */}
        <div className="lg:hidden">
          <label
            htmlFor="mobile-thread-select"
            className="block text-xs font-medium text-slate-700"
          >
            Shipment thread
          </label>
          <select
            id="mobile-thread-select"
            value={selectedId}
            onChange={(e) => setSelectedId(e.target.value)}
            className="mt-1 h-10 w-full rounded-lg border border-slate-300 bg-white px-3 text-sm text-slate-900"
          >
            {threads.map((t) => (
              <option key={t.id} value={String(t.id)}>
                {t.awb} · {t.brand} ({prettyEnum(t.status)})
              </option>
            ))}
          </select>
        </div>

        {/* Desktop thread picker */}
        <aside className="hidden rounded-xl border border-slate-200 bg-white p-3 lg:col-span-4 lg:block">
          <p className="px-2 pb-2 text-xs font-semibold text-slate-700">
            Shipment threads
          </p>
          <div className="max-h-[600px] space-y-1.5 overflow-y-auto pr-0.5">
            {threads.map((t) => {
              const active = String(t.id) === String(selectedId);
              return (
                <button
                  key={t.id}
                  type="button"
                  onClick={() => setSelectedId(String(t.id))}
                  className={`w-full rounded-lg border px-3 py-2.5 text-left text-xs transition-colors ${
                    active
                      ? "border-blue-200 bg-blue-50 text-slate-900"
                      : "border-transparent text-slate-800 hover:bg-slate-50"
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-mono-data font-semibold text-slate-900">
                      {t.awb}
                    </span>
                    <span className="text-[11px] font-medium text-slate-500">
                      {langLabel(t.language)}
                    </span>
                  </div>
                  <p className="mt-0.5 truncate text-[11px] text-slate-600">
                    {t.brand} · {t.customerName} · {prettyEnum(t.reasonCode)}
                  </p>
                  <div className="mt-1.5">
                    <StatusPill className={statusColor(t.status)}>
                      {prettyEnum(t.status)}
                    </StatusPill>
                  </div>
                </button>
              );
            })}
          </div>
        </aside>

        {/* WhatsApp Chat Window */}
        <section
          aria-label="Customer chat window"
          className="flex flex-col overflow-hidden rounded-xl border border-slate-200 bg-[#EFEAE2] lg:col-span-8"
        >
          <div className="flex flex-wrap items-center justify-between gap-2 bg-[#075E54] px-4 py-3 text-white">
            <div>
              <p className="text-sm font-semibold">Dellivery Support</p>
              <p className="text-[11px] text-emerald-100">
                {detail
                  ? `${detail.shipment.awb} · ${prettyEnum(detail.status)}`
                  : "Select a shipment"}
              </p>
            </div>
            <button
              type="button"
              onClick={startOutreach}
              disabled={sending || !detail}
              className="inline-flex h-8 items-center gap-1.5 rounded-lg bg-white/15 px-3 text-xs font-medium text-white transition-colors hover:bg-white/25 disabled:opacity-50"
            >
              <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
              Trigger initial offer
            </button>
          </div>

          <div
            className="flex-1 space-y-2.5 overflow-y-auto p-4"
            style={{ minHeight: "360px", maxHeight: "460px" }}
          >
            {detail?.messages.map((m) => {
              const isCustomer = m.sender === "CUSTOMER";
              const isSystem = m.sender === "SYSTEM";
              return (
                <div
                  key={m.id}
                  className={`flex ${
                    isSystem
                      ? "justify-center"
                      : isCustomer
                      ? "justify-end"
                      : "justify-start"
                  }`}
                >
                  <div
                    className={`max-w-[85%] rounded-xl px-3.5 py-2 text-[13px] leading-relaxed shadow-sm ${
                      isSystem
                        ? "border border-amber-200 bg-amber-50 text-xs text-amber-900"
                        : isCustomer
                        ? "bg-[#D9FDD3] text-slate-900"
                        : "bg-white text-slate-900"
                    }`}
                  >
                    <p>{m.content}</p>
                    {m.piiMasked && (
                      <p className="mt-1 flex items-center gap-1 text-[11px] font-medium text-emerald-800">
                        <ShieldCheck className="h-3 w-3" aria-hidden="true" />
                        Scrubbed before AI: {m.piiCategoriesRedacted}
                      </p>
                    )}
                  </div>
                </div>
              );
            })}

            {/* Structured Address Card (ADR-0003) */}
            {detail?.showAddressCard && (
              <form
                onSubmit={submitAddress}
                className="mx-auto mt-3 max-w-md rounded-xl border border-emerald-200 bg-white p-4 shadow-sm"
              >
                <div className="mb-3 flex items-center gap-2 text-xs font-semibold text-emerald-800">
                  <MapPin className="h-4 w-4 text-emerald-600" aria-hidden="true" />
                  Secure address card (bypasses AI)
                </div>
                <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                  <div>
                    <label htmlFor="addr-house" className="block text-[11px] font-medium text-slate-700">
                      House / flat no.
                    </label>
                    <input
                      id="addr-house"
                      required
                      value={address.houseNo}
                      onChange={(e) => setAddress({ ...address, houseNo: e.target.value })}
                      className="mt-0.5 h-9 w-full rounded-md border border-slate-300 px-2.5 text-xs focus:border-emerald-600 focus:outline-none focus:ring-2 focus:ring-emerald-600/15"
                    />
                  </div>
                  <div>
                    <label htmlFor="addr-street" className="block text-[11px] font-medium text-slate-700">
                      Street / area
                    </label>
                    <input
                      id="addr-street"
                      required
                      value={address.street}
                      onChange={(e) => setAddress({ ...address, street: e.target.value })}
                      className="mt-0.5 h-9 w-full rounded-md border border-slate-300 px-2.5 text-xs focus:border-emerald-600 focus:outline-none focus:ring-2 focus:ring-emerald-600/15"
                    />
                  </div>
                  <div>
                    <label htmlFor="addr-landmark" className="block text-[11px] font-medium text-slate-700">
                      Landmark
                    </label>
                    <input
                      id="addr-landmark"
                      required
                      value={address.landmark}
                      onChange={(e) => setAddress({ ...address, landmark: e.target.value })}
                      className="mt-0.5 h-9 w-full rounded-md border border-slate-300 px-2.5 text-xs focus:border-emerald-600 focus:outline-none focus:ring-2 focus:ring-emerald-600/15"
                    />
                  </div>
                  <div>
                    <label htmlFor="addr-city" className="block text-[11px] font-medium text-slate-700">
                      City
                    </label>
                    <input
                      id="addr-city"
                      required
                      value={address.city}
                      onChange={(e) => setAddress({ ...address, city: e.target.value })}
                      className="mt-0.5 h-9 w-full rounded-md border border-slate-300 px-2.5 text-xs focus:border-emerald-600 focus:outline-none focus:ring-2 focus:ring-emerald-600/15"
                    />
                  </div>
                  <div className="sm:col-span-2">
                    <label htmlFor="addr-pin" className="block text-[11px] font-medium text-slate-700">
                      6-digit pincode (try 560001 valid or 999999 unserviceable)
                    </label>
                    <input
                      id="addr-pin"
                      required
                      inputMode="numeric"
                      pattern="[1-9][0-9]{5}"
                      value={address.pincode}
                      onChange={(e) => setAddress({ ...address, pincode: e.target.value })}
                      className="font-mono-data mt-0.5 h-9 w-full rounded-md border border-slate-300 px-2.5 text-xs focus:border-emerald-600 focus:outline-none focus:ring-2 focus:ring-emerald-600/15"
                    />
                  </div>
                </div>
                <button
                  type="submit"
                  disabled={sending}
                  className="mt-3 h-9 w-full rounded-lg bg-emerald-600 text-xs font-semibold text-white transition-colors hover:bg-emerald-700 disabled:opacity-50"
                >
                  Verify pincode & save address
                </button>
              </form>
            )}
          </div>

          {error && (
            <div className="px-4 pb-2">
              <ErrorBanner message={error} />
            </div>
          )}

          {detail?.lastDecision && (
            <div className="mx-4 mb-2 flex flex-wrap items-center gap-x-3 gap-y-1 rounded-lg border border-blue-200 bg-blue-50 px-3 py-2 text-xs text-blue-900">
              <span className="inline-flex items-center gap-1 font-semibold">
                <Sparkles className="h-3.5 w-3.5 text-blue-600" aria-hidden="true" />
                {detail.lastDecision.source}
              </span>
              <span>
                Intent: <strong>{prettyEnum(detail.lastDecision.intent)}</strong>{" "}
                <span className="tabular-nums">
                  ({Math.round(detail.lastDecision.intentConfidence * 100)}%)
                </span>
              </span>
              <span>
                Sentiment: <strong>{prettyEnum(detail.lastDecision.sentiment)}</strong>
              </span>
              <span className="tabular-nums">
                Risk: <strong>{Math.round(detail.lastDecision.escalationScore * 100)}%</strong>
              </span>
            </div>
          )}

          <div className="border-t border-slate-200 bg-white px-4 py-3">
            <div className="mb-2.5 flex flex-wrap gap-1.5">
              {QUICK_SCENARIOS.map((sc) => (
                <button
                  key={sc.label}
                  type="button"
                  disabled={sending}
                  onClick={() => sendMessage(sc.text)}
                  className="rounded-full border border-slate-300 bg-slate-50 px-2.5 py-1 text-[11px] font-medium text-slate-700 transition-colors hover:border-blue-400 hover:bg-blue-50 hover:text-blue-800 disabled:opacity-50"
                >
                  {sc.label}
                </button>
              ))}
            </div>
            <form
              onSubmit={(e) => {
                e.preventDefault();
                sendMessage(draft);
              }}
              className="flex gap-2"
            >
              <label htmlFor="sim-draft" className="sr-only">
                Customer message
              </label>
              <input
                id="sim-draft"
                type="text"
                placeholder="Type a message in English, Hindi, Hinglish, or Tamil..."
                value={draft}
                onChange={(e) => setDraft(e.target.value)}
                className="h-10 flex-1 rounded-full border border-slate-300 bg-white px-4 text-sm text-slate-900 placeholder:text-slate-400 focus:border-[#075E54] focus:outline-none focus:ring-2 focus:ring-[#075E54]/15"
              />
              <button
                type="submit"
                aria-label="Send message"
                disabled={sending || !draft.trim()}
                className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-[#075E54] text-white transition-colors hover:bg-[#064E46] disabled:opacity-50"
              >
                <Send className="h-4 w-4" aria-hidden="true" />
              </button>
            </form>
          </div>
        </section>
      </main>
    </div>
  );
}

export default function SimulatorPage() {
  return (
    <Suspense
      fallback={
        <div className="p-8 text-sm text-slate-500">Loading simulator...</div>
      }
    >
      <SimulatorContent />
    </Suspense>
  );
}
