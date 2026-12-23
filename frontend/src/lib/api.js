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

  if ((res.status === 401 || res.status === 403) && auth && typeof window !== "undefined") {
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
      return "border-emerald-300 bg-white text-emerald-800";
    case "ESCALATED":
      return "border-rose-300 bg-white text-rose-700";
    case "RTO_CONFIRMED":
    case "OPTED_OUT":
      return "border-zinc-300 bg-zinc-50 text-zinc-700";
    case "COLLECTING_DETAILS":
    case "WAITING_FOR_CONFIRMATION":
      return "border-amber-300 bg-white text-amber-800";
    case "WAITING_FOR_CUSTOMER":
      return "border-zinc-300 bg-white text-zinc-700";
    default:
      return "border-zinc-200 bg-white text-zinc-700";
  }
}

export function sentimentColor(sentiment) {
  switch (sentiment) {
    case "ANGRY":
    case "ABUSIVE":
      return "border-rose-300 bg-white text-rose-700";
    case "FRUSTRATED":
    case "CONFUSED":
      return "border-amber-300 bg-white text-amber-800";
    case "CALM":
      return "border-emerald-300 bg-white text-emerald-800";
    default:
      return "border-zinc-200 bg-white text-zinc-700";
  }
}

export function langLabel(code) {
  switch ((code || "").toLowerCase()) {
    case "hi":
      return "हिन्दी";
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
