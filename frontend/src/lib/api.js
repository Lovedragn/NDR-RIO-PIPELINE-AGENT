const API_BASE =
  process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080";

const TOKEN_KEY = "ndr_ops_token";
const USER_KEY = "ndr_ops_user";

export function getToken() {
  if (typeof window === "undefined") return null;
  return localStorage.getItem(TOKEN_KEY);
}

export function getUser() {
  if (typeof window === "undefined") return null;
  const raw = localStorage.getItem(USER_KEY);
  try {
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
}

export function saveAuth(data) {
  if (typeof window === "undefined") return;
  localStorage.setItem(TOKEN_KEY, data.token);
  localStorage.setItem(
    USER_KEY,
    JSON.stringify({
      email: data.email,
      fullName: data.fullName,
      role: data.role,
    })
  );
}

export function clearAuth() {
  if (typeof window === "undefined") return;
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
}

export async function apiFetch(path, options = {}, { auth = true } = {}) {
  const headers = {
    "Content-Type": "application/json",
    ...(options.headers || {}),
  };

  if (auth) {
    const token = getToken();
    if (token) {
      headers.Authorization = `Bearer ${token}`;
    }
  }

  const res = await fetch(`${API_BASE}${path}`, {
    ...options,
    headers,
    cache: "no-store",
  });

  if (res.status === 401 && auth && typeof window !== "undefined") {
    clearAuth();
    window.location.href = "/login";
    throw new Error("Session expired. Please sign in again.");
  }

  const text = await res.text();
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = { raw: text };
  }

  if (!res.ok) {
    throw new Error(json?.error || `Request failed (${res.status})`);
  }

  return json;
}

export function statusColor(status) {
  switch (status) {
    case "RESOLVED":
    case "OUT_FOR_REATTEMPT":
    case "ADDRESS_UPDATED":
    case "SWITCHED_TO_PREPAID":
    case "DELIVERED":
      return "bg-emerald-50 text-emerald-800 ring-emerald-200";
    case "ESCALATED":
      return "bg-rose-50 text-rose-800 ring-rose-200";
    case "RTO_CONFIRMED":
    case "OPTED_OUT":
      return "bg-slate-100 text-slate-700 ring-slate-300";
    case "COLLECTING_DETAILS":
    case "WAITING_FOR_CONFIRMATION":
      return "bg-amber-50 text-amber-800 ring-amber-200";
    case "WAITING_FOR_CUSTOMER":
      return "bg-sky-50 text-sky-800 ring-sky-200";
    default:
      return "bg-slate-50 text-slate-700 ring-slate-200";
  }
}

export function sentimentColor(sentiment) {
  switch (sentiment) {
    case "ANGRY":
    case "ABUSIVE":
      return "bg-rose-50 text-rose-800 ring-rose-200";
    case "FRUSTRATED":
    case "CONFUSED":
      return "bg-amber-50 text-amber-800 ring-amber-200";
    case "CALM":
      return "bg-emerald-50 text-emerald-800 ring-emerald-200";
    default:
      return "bg-slate-50 text-slate-700 ring-slate-200";
  }
}

export function langLabel(code) {
  switch ((code || "").toLowerCase()) {
    case "hi":
      return "हिन्दी";
    case "hinglish":
      return "Hinglish";
    case "ta":
      return "தமிழ்";
    default:
      return "English";
  }
}

export function prettyEnum(val) {
  if (!val) return "—";
  return val
    .toLowerCase()
    .split("_")
    .map((w) => w.charAt(0).toUpperCase() + w.slice(1))
    .join(" ");
}
