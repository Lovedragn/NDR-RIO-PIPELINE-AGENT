"use client";

import { Suspense, useEffect, useState } from "react";
import { useSearchParams } from "next/navigation";
import Link from "next/link";
import {
  Activity,
  ArrowLeft,
  ChevronDown,
  FlaskConical,
  MapPin,
  RotateCcw,
  Send,
  ShieldCheck,
  Sparkles,
} from "lucide-react";
import { ErrorBanner, StatusPill } from "@/components/ui";
import { apiFetch, langLabel, prettyEnum, statusColor } from "@/lib/api";

const TEST_SCENARIOS = [
  { label: "STOP opt-out (Java)", text: "STOP", expected: "JAVA_RULE" },
  { label: "Who are you? (Gen AI)", text: "Hi, my name is Sujit. Who are you?", expected: "GENERATIVE_MODEL" },
  { label: "Thanks (Java)", text: "Thanks", expected: "JAVA_RULE" },
  { label: "Bare OK (safe clarify)", text: "OK", expected: "JAVA_RULE" },
  { label: "Sounds good (Decision 2)", text: "Sounds good", expected: "DECISION_MODEL" },
  { label: "Tomorrow eve (Decision 2)", text: "Yes, tomorrow evening works fine", expected: "DECISION_MODEL" },
  { label: "Hindi reschedule", text: "Kal shaam bhej do please", expected: "DECISION_MODEL" },
  { label: "Tamil prepaid", text: "பணம் இல்லை, ஆன்லைன் கட்டணம் செலுத்தலாமா?", expected: "DECISION_MODEL" },
  { label: "Refuse order", text: "I don't want this product anymore, cancel it", expected: "DECISION_MODEL" },
  {
    label: "Birthday urgency (Gen AI)",
    text: "I called the delivery man several times and asked him to wait 10 minutes, but he cancelled my order. It's for my daughter's birthday!",
    expected: "GENERATIVE_MODEL",
  },
  {
    label: "Delivery wasted time (Gen AI)",
    text: "Your delivery man wasted my time",
    expected: "GENERATIVE_MODEL",
  },
  {
    label: "Multi-request address+slot",
    text: "Please change my address and deliver tomorrow",
    expected: "GENERATIVE_MODEL",
  },
  {
    label: "Address + PII scrub",
    text: "My address is wrong, Flat 302 Shanti Apartments near SBI ATM 560034 call 9876543210",
    expected: "DECISION_MODEL",
  },
  {
    label: "Conflicting intent",
    text: "Yes deliver tomorrow wait no cancel it",
    expected: "GENERATIVE_MODEL",
  },
  {
    label: "Never ordered",
    text: "I never ordered this",
    expected: "DECISION_MODEL",
  },
];

function methodBadgeStyle(method) {
  if (method === "JAVA_RULE") return "border border-emerald-300 bg-white text-emerald-800";
  if (method === "GENERATIVE_MODEL") return "border border-zinc-900 bg-zinc-950 text-white";
  return "border border-zinc-300 bg-white text-zinc-800";
}

function SimulatorContent() {
  const searchParams = useSearchParams();
  const initialId = searchParams.get("conversationId");

  const [threads, setThreads] = useState([]);
  const [selectedId, setSelectedId] = useState(initialId || "");
  const [detail, setDetail] = useState(null);
  const [metrics, setMetrics] = useState(null);
  const [panelTab, setPanelTab] = useState("inspector");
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

  async function loadMetrics() {
    try {
      const m = await apiFetch("/api/simulator/metrics", {}, { auth: false });
      setMetrics(m);
    } catch {
      // Non-blocking telemetry
    }
  }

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
      loadMetrics();
    } catch (err) {
      setError(err.message);
    }
  }

  useEffect(() => {
    loadThreads().catch((e) => setError(e.message));
    loadMetrics();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (selectedId) loadThread(selectedId);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selectedId]);

  async function sendMessage(text, buttonPayload = null) {
    if (!selectedId || !text.trim()) return;
    setSending(true);
    setError("");
    try {
      const body = { message: text.trim(), language };
      if (buttonPayload) body.buttonPayload = buttonPayload;
      const data = await apiFetch(
        `/api/simulator/conversations/${selectedId}/message`,
        {
          method: "POST",
          body: JSON.stringify(body),
        },
        { auth: false }
      );
      setDetail(data);
      setDraft("");
      loadThreads();
      loadMetrics();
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
      const threadLang = detail?.language || "en";
      const query = language && language !== threadLang ? `?language=${language}` : "";
      const data = await apiFetch(
        `/api/simulator/conversations/${selectedId}/start${query}`,
        { method: "POST" },
        { auth: false }
      );
      setDetail(data);
      setLanguage(data.language || "en");
      loadMetrics();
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
      loadMetrics();
    } catch (err) {
      setError(err.message);
    } finally {
      setSending(false);
    }
  }

  const routing = detail?.lastDecision || null;

  return (
    <div className="min-h-screen bg-white text-zinc-950">
      <header className="sticky top-0 z-10 border-b border-zinc-200 bg-white px-4 py-3 sm:px-6">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-3">
            <Link
              href="/ops"
              className="inline-flex h-8 items-center gap-1.5 rounded-md border border-zinc-200 bg-white px-3 text-xs font-medium text-zinc-900 transition-colors hover:border-zinc-400 hover:bg-zinc-50"
            >
              <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />
              Ops console
            </Link>
            <div>
              <h1 className="text-sm font-semibold text-zinc-950">
                Customer Simulator
              </h1>
              <p className="text-[11px] text-zinc-500">
                Hybrid AI routing (Java / Decision 2 / Gemini) with local PII scrub
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            <label htmlFor="sim-language" className="sr-only">
              Preferred language
            </label>
            <div className="relative">
              <select
                id="sim-language"
                value={language}
                onChange={(e) => setLanguage(e.target.value)}
                className="h-8 appearance-none rounded-md border border-zinc-200 bg-white pl-2.5 pr-8 text-xs font-medium text-zinc-900 focus:border-zinc-950 focus:outline-none focus:ring-1 focus:ring-zinc-950"
              >
                <option value="en">English</option>
                <option value="hi">हिन्दी (Hindi)</option>
                <option value="ta">தமிழ் (Tamil)</option>
              </select>
              <ChevronDown
                className="pointer-events-none absolute right-2 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-zinc-500"
                aria-hidden="true"
              />
            </div>
            {detail && (
              <Link
                href={`/ops/conversations/${detail.id}`}
                className="inline-flex h-8 items-center rounded-md border border-blue-600 bg-blue-600 px-3 text-xs font-medium text-white transition-colors hover:bg-blue-700"
              >
                Inspect in Ops
              </Link>
            )}
          </div>
        </div>
      </header>

      <main className="mx-auto grid max-w-7xl gap-4 px-4 py-5 sm:px-6 lg:grid-cols-12">
        {/* Mobile thread picker */}
        <div className="lg:hidden">
          <label
            htmlFor="mobile-thread-select"
            className="block text-xs font-medium text-zinc-700"
          >
            Shipment thread
          </label>
          <div className="relative mt-1">
            <select
              id="mobile-thread-select"
              value={selectedId}
              onChange={(e) => setSelectedId(e.target.value)}
              className="h-10 w-full appearance-none rounded-md border border-zinc-200 bg-white pl-3 pr-9 text-sm text-zinc-950 focus:border-zinc-950 focus:outline-none focus:ring-1 focus:ring-zinc-950"
            >
              {threads.map((t) => (
                <option key={t.id} value={String(t.id)}>
                  {t.awb} · {t.brand} ({prettyEnum(t.status)})
                </option>
              ))}
            </select>
            <ChevronDown
              className="pointer-events-none absolute right-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-zinc-500"
              aria-hidden="true"
            />
          </div>
        </div>

        {/* Thread picker */}
        <aside className="hidden rounded-md border border-zinc-200 bg-white lg:col-span-3 lg:block">
          <div className="border-b border-zinc-200 px-4 py-3">
            <p className="text-xs font-semibold text-zinc-950">
              Shipment threads
            </p>
          </div>
          <div className="max-h-[600px] divide-y divide-zinc-200 overflow-y-auto">
            {threads.map((t) => {
              const active = String(t.id) === String(selectedId);
              return (
                <button
                  key={t.id}
                  type="button"
                  onClick={() => setSelectedId(String(t.id))}
                  className={`w-full px-4 py-3 text-left text-xs transition-colors ${
                    active
                      ? "bg-zinc-50 text-zinc-950"
                      : "bg-white text-zinc-800 hover:bg-zinc-50"
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-mono-data font-medium text-zinc-950">
                      {active ? "● " : ""}
                      {t.awb}
                    </span>
                    <span className="text-[11px] text-zinc-500">
                      {langLabel(t.language)}
                    </span>
                  </div>
                  <p className="mt-0.5 truncate text-[11px] text-zinc-600">
                    {t.brand} · {prettyEnum(t.reasonCode)}
                  </p>
                  <div className="mt-2">
                    <StatusPill className={statusColor(t.status)}>
                      {prettyEnum(t.status)}
                    </StatusPill>
                  </div>
                </button>
              );
            })}
          </div>
        </aside>

        {/* Pure White Hairline Chat Window */}
        <section
          aria-label="Customer chat window"
          className="flex flex-col overflow-hidden rounded-md border border-zinc-200 bg-white lg:col-span-5"
        >
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-zinc-200 bg-white px-4 py-3">
            <div className="flex items-center gap-2">
              <span className="h-2 w-2 rounded-full bg-emerald-600" aria-hidden="true" />
              <div>
                <p className="text-xs font-semibold text-zinc-950">Dellivery Support</p>
                <p className="font-mono-data text-[11px] text-zinc-500">
                  {detail
                    ? `${detail.shipment.awb} · ${prettyEnum(detail.status)}`
                    : "Select a shipment"}
                </p>
              </div>
            </div>
            <button
              type="button"
              onClick={startOutreach}
              disabled={sending || !detail}
              className="inline-flex h-8 items-center gap-1.5 rounded-md border border-zinc-200 bg-white px-2.5 text-xs font-medium text-zinc-900 transition-colors hover:border-zinc-400 hover:bg-zinc-50 disabled:opacity-45"
            >
              <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
              Start offer
            </button>
          </div>

          <div
            className="flex-1 space-y-2.5 overflow-y-auto bg-white p-4"
            style={{ minHeight: "360px", maxHeight: "460px" }}
          >
            {detail?.messages.map((m, idx) => {
              const isCustomer = m.sender === "CUSTOMER";
              const isSystem = m.sender === "SYSTEM";
              const isLatestAi =
                !isCustomer &&
                !isSystem &&
                idx === detail.messages.length - 1;
              const buttons = isLatestAi
                ? detail?.lastDecision?.interactiveButtons || []
                : [];
              return (
                <div
                  key={m.id}
                  className={`flex flex-col ${
                    isSystem
                      ? "items-center"
                      : isCustomer
                      ? "items-end"
                      : "items-start"
                  }`}
                >
                  <div
                    className={`max-w-[85%] rounded-md px-3.5 py-2 text-[13px] leading-relaxed ${
                      isSystem
                        ? "border border-zinc-200 bg-zinc-50 text-xs text-zinc-600"
                        : isCustomer
                        ? "border border-zinc-950 bg-zinc-950 text-white"
                        : "border border-zinc-200 bg-white text-zinc-950"
                    }`}
                  >
                    <p className="whitespace-pre-line">{m.content}</p>
                    {m.piiMasked && (
                      <p
                        className={`mt-1 flex items-center gap-1 text-[11px] font-medium ${
                          isCustomer ? "text-emerald-300" : "text-emerald-800"
                        }`}
                      >
                        <ShieldCheck className="h-3 w-3" aria-hidden="true" />
                        Scrubbed: {m.piiCategoriesRedacted}
                      </p>
                    )}
                  </div>

                  {/* WhatsApp-style interactive reply buttons */}
                  {buttons.length > 0 && (
                    <div
                      role="group"
                      aria-label="Quick reply actions"
                      className="mt-1.5 w-full max-w-[85%] overflow-hidden rounded-md border border-zinc-200 bg-white shadow-xs"
                    >
                      <div className="divide-y divide-zinc-200">
                        {buttons.map((btn) => {
                          const isCancel = btn.payload === "ACTION:CANCEL_RTO";
                          const isSlot = btn.payload?.startsWith("ACTION:RESCHEDULE_SLOT:");
                          const isConfirm = btn.payload === "ACTION:CONFIRM_PENDING";
                          return (
                            <button
                              key={btn.payload}
                              type="button"
                              disabled={sending}
                              onClick={() => sendMessage(btn.message, btn.payload)}
                              className={`flex w-full items-center justify-center gap-1.5 px-3 py-2 text-[12px] font-medium transition-colors disabled:opacity-45 ${
                                isCancel
                                  ? "text-rose-700 hover:bg-rose-50"
                                  : isConfirm || isSlot
                                  ? "text-emerald-700 hover:bg-emerald-50"
                                  : "text-emerald-700 hover:bg-zinc-50"
                              }`}
                            >
                              <span aria-hidden="true">↩</span>
                              {btn.label}
                            </button>
                          );
                        })}
                      </div>
                    </div>
                  )}
                </div>
              );
            })}

            {/* Structured Address Card (ADR-0003) */}
            {detail?.showAddressCard && (
              <form
                onSubmit={submitAddress}
                className="mx-auto mt-3 max-w-md rounded-md border border-zinc-300 bg-white p-4"
              >
                <div className="mb-3 flex items-center gap-2 text-xs font-semibold text-zinc-950">
                  <MapPin className="h-3.5 w-3.5 text-zinc-950" aria-hidden="true" />
                  Secure address card (bypasses AI)
                </div>
                <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                  <div>
                    <label htmlFor="addr-house" className="block text-[11px] font-medium text-zinc-700">
                      House / flat no.
                    </label>
                    <input
                      id="addr-house"
                      required
                      value={address.houseNo}
                      onChange={(e) => setAddress({ ...address, houseNo: e.target.value })}
                      className="mt-0.5 h-9 w-full rounded-md border border-zinc-200 px-2.5 text-xs focus:border-zinc-950 focus:outline-none focus:ring-1 focus:ring-zinc-950"
                    />
                  </div>
                  <div>
                    <label htmlFor="addr-street" className="block text-[11px] font-medium text-zinc-700">
                      Street / area
                    </label>
                    <input
                      id="addr-street"
                      required
                      value={address.street}
                      onChange={(e) => setAddress({ ...address, street: e.target.value })}
                      className="mt-0.5 h-9 w-full rounded-md border border-zinc-200 px-2.5 text-xs focus:border-zinc-950 focus:outline-none focus:ring-1 focus:ring-zinc-950"
                    />
                  </div>
                  <div>
                    <label htmlFor="addr-landmark" className="block text-[11px] font-medium text-zinc-700">
                      Landmark
                    </label>
                    <input
                      id="addr-landmark"
                      required
                      value={address.landmark}
                      onChange={(e) => setAddress({ ...address, landmark: e.target.value })}
                      className="mt-0.5 h-9 w-full rounded-md border border-zinc-200 px-2.5 text-xs focus:border-zinc-950 focus:outline-none focus:ring-1 focus:ring-zinc-950"
                    />
                  </div>
                  <div>
                    <label htmlFor="addr-city" className="block text-[11px] font-medium text-zinc-700">
                      City
                    </label>
                    <input
                      id="addr-city"
                      required
                      value={address.city}
                      onChange={(e) => setAddress({ ...address, city: e.target.value })}
                      className="mt-0.5 h-9 w-full rounded-md border border-zinc-200 px-2.5 text-xs focus:border-zinc-950 focus:outline-none focus:ring-1 focus:ring-zinc-950"
                    />
                  </div>
                  <div className="sm:col-span-2">
                    <label htmlFor="addr-pin" className="block text-[11px] font-medium text-zinc-700">
                      6-digit pincode (try 560001 valid or 999999 unserviceable)
                    </label>
                    <input
                      id="addr-pin"
                      required
                      inputMode="numeric"
                      pattern="[1-9][0-9]{5}"
                      value={address.pincode}
                      onChange={(e) => setAddress({ ...address, pincode: e.target.value })}
                      className="font-mono-data mt-0.5 h-9 w-full rounded-md border border-zinc-200 px-2.5 text-xs focus:border-zinc-950 focus:outline-none focus:ring-1 focus:ring-zinc-950"
                    />
                  </div>
                </div>
                <button
                  type="submit"
                  disabled={sending}
                  className="mt-3 h-9 w-full rounded-md border border-zinc-950 bg-zinc-950 text-xs font-medium text-white transition-colors hover:bg-zinc-800 disabled:opacity-45"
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

          <div className="border-t border-zinc-200 bg-white px-4 py-3">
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
                placeholder="Type in English, Hindi, or Tamil..."
                value={draft}
                onChange={(e) => setDraft(e.target.value)}
                className="h-10 flex-1 rounded-md border border-zinc-200 bg-white px-3 text-sm text-zinc-950 placeholder:text-zinc-400 focus:border-zinc-950 focus:outline-none focus:ring-1 focus:ring-zinc-950"
              />
              <button
                type="submit"
                aria-label="Send message"
                disabled={sending || !draft.trim()}
                className="flex h-10 w-10 shrink-0 items-center justify-center rounded-md border border-blue-600 bg-blue-600 text-white transition-colors hover:bg-blue-700 disabled:opacity-45"
              >
                <Send className="h-4 w-4" aria-hidden="true" />
              </button>
            </form>
          </div>
        </section>

        {/* Developer Panel: Routing Inspector + Testing Panel */}
        <aside className="flex flex-col rounded-md border border-zinc-200 bg-white lg:col-span-4">
          <div className="grid grid-cols-2 border-b border-zinc-200">
            <button
              type="button"
              onClick={() => setPanelTab("inspector")}
              className={`flex items-center justify-center gap-1.5 border-b-2 py-3 text-xs font-medium transition-colors ${
                panelTab === "inspector"
                  ? "border-zinc-950 text-zinc-950"
                  : "border-transparent text-zinc-500 hover:text-zinc-950"
              }`}
            >
              <Activity className="h-3.5 w-3.5" aria-hidden="true" />
              Routing inspector
            </button>
            <button
              type="button"
              onClick={() => setPanelTab("testing")}
              className={`flex items-center justify-center gap-1.5 border-b-2 py-3 text-xs font-medium transition-colors ${
                panelTab === "testing"
                  ? "border-zinc-950 text-zinc-950"
                  : "border-transparent text-zinc-500 hover:text-zinc-950"
              }`}
            >
              <FlaskConical className="h-3.5 w-3.5" aria-hidden="true" />
              Testing panel
            </button>
          </div>

          {panelTab === "inspector" ? (
            <div className="flex-1 space-y-4 p-4 text-xs">
              {routing ? (
                <>
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-zinc-500">Processing method</span>
                    <span
                      className={`rounded px-2 py-0.5 text-[11px] font-medium ${methodBadgeStyle(
                        routing.processingMethod
                      )}`}
                    >
                      {routing.processingMethod || "DECISION_MODEL"}
                    </span>
                  </div>

                  <dl className="divide-y divide-zinc-200 rounded-md border border-zinc-200">
                    <div className="flex justify-between px-3 py-2">
                      <dt className="text-zinc-500">Intent</dt>
                      <dd className="font-medium text-zinc-950">
                        {prettyEnum(routing.intent || "—")}
                      </dd>
                    </div>
                    <div className="flex justify-between px-3 py-2">
                      <dt className="text-zinc-500">Sentiment</dt>
                      <dd className="font-medium text-zinc-950">
                        {prettyEnum(routing.sentiment || "—")}
                      </dd>
                    </div>
                    <div className="flex justify-between px-3 py-2">
                      <dt className="text-zinc-500">Urgency</dt>
                      <dd className="font-medium text-zinc-950">
                        {routing.urgency || "LOW"}
                      </dd>
                    </div>
                    <div className="flex justify-between px-3 py-2">
                      <dt className="text-zinc-500">Confidence</dt>
                      <dd className="font-mono-data font-medium text-zinc-950 tabular-nums">
                        {routing.intentConfidence != null
                          ? `${Math.round(routing.intentConfidence * 100)}%`
                          : "—"}
                      </dd>
                    </div>
                    <div className="flex justify-between gap-2 px-3 py-2">
                      <dt className="text-zinc-500">Emotion signals</dt>
                      <dd className="text-right font-medium text-zinc-800">
                        {Array.isArray(routing.emotionSignals) &&
                        routing.emotionSignals.length > 0
                          ? routing.emotionSignals.join(", ")
                          : "None"}
                      </dd>
                    </div>
                    <div className="flex justify-between px-3 py-2">
                      <dt className="text-zinc-500">Selected action</dt>
                      <dd className="font-medium text-zinc-950">
                        {prettyEnum(routing.selectedAction || "—")}
                      </dd>
                    </div>
                    <div className="flex justify-between px-3 py-2">
                      <dt className="text-zinc-500">Human handover</dt>
                      <dd
                        className={`font-medium ${
                          routing.requiresHumanHandover
                            ? "text-rose-700"
                            : "text-emerald-800"
                        }`}
                      >
                        {routing.requiresHumanHandover ? "Required" : "Not required"}
                      </dd>
                    </div>
                    <div className="px-3 py-2">
                      <dt className="text-zinc-500">Routing reason</dt>
                      <dd className="mt-0.5 text-zinc-800">
                        {routing.routingReason || "—"}
                      </dd>
                    </div>
                  </dl>
                </>
              ) : (
                <div className="rounded-md border border-dashed border-zinc-300 p-4 text-center text-zinc-500">
                  <Sparkles className="mx-auto mb-1.5 h-4 w-4 text-zinc-400" aria-hidden="true" />
                  Send a message or click a reply button to inspect routing metadata.
                </div>
              )}

              {metrics && (
                <div className="rounded-md border border-zinc-200 bg-white p-3">
                  <p className="mb-2 font-medium text-zinc-950">
                    Session routing telemetry
                  </p>
                  <div className="grid grid-cols-2 gap-2 text-[11px] tabular-nums">
                    <div>
                      <span className="text-zinc-500">Java rules</span>
                      <p className="font-medium text-emerald-800">
                        {metrics.javaOnlyCount} ({metrics.javaRuleSharePct}%)
                      </p>
                    </div>
                    <div>
                      <span className="text-zinc-500">Decision 2</span>
                      <p className="font-medium text-zinc-950">
                        {metrics.decisionModelCalls}
                      </p>
                    </div>
                    <div>
                      <span className="text-zinc-500">Generative AI</span>
                      <p className="font-medium text-zinc-950">
                        {metrics.generativeModelCalls}
                      </p>
                    </div>
                    <div>
                      <span className="text-zinc-500">Avg latency / errors</span>
                      <p className="font-medium text-zinc-950">
                        {metrics.avgLatencyMs}ms / {metrics.aiFailures}
                      </p>
                    </div>
                  </div>
                </div>
              )}
            </div>
          ) : (
            <div className="flex-1 overflow-y-auto">
              <p className="border-b border-zinc-200 px-4 py-2.5 text-[11px] text-zinc-500">
                Developer scenarios — clicks send directly into the active thread.
              </p>
              <div className="divide-y divide-zinc-200">
                {TEST_SCENARIOS.map((sc) => (
                  <button
                    key={sc.label}
                    type="button"
                    disabled={sending || !detail}
                    onClick={() => {
                      sendMessage(sc.text);
                      setPanelTab("inspector");
                    }}
                    className="w-full bg-white px-4 py-2.5 text-left transition-colors hover:bg-zinc-50 disabled:opacity-45"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-xs font-medium text-zinc-950">
                        {sc.label}
                      </span>
                      <span
                        className={`rounded px-1.5 py-0.5 text-[10px] font-medium ${methodBadgeStyle(
                          sc.expected
                        )}`}
                      >
                        {sc.expected}
                      </span>
                    </div>
                    <p className="mt-0.5 truncate text-[11px] text-zinc-500">
                      {sc.text}
                    </p>
                  </button>
                ))}
              </div>
            </div>
          )}
        </aside>
      </main>
    </div>
  );
}

export default function SimulatorPage() {
  return (
    <Suspense
      fallback={
        <div className="bg-white p-8 text-sm text-zinc-500">Loading simulator...</div>
      }
    >
      <SimulatorContent />
    </Suspense>
  );
}
