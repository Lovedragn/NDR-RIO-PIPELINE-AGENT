"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import { ArrowRight, ShieldCheck } from "lucide-react";
import { apiFetch, saveAuth } from "@/lib/api";
import { Button, ErrorBanner } from "@/components/ui";

export default function LoginPage() {
  const router = useRouter();
  const [email, setEmail] = useState("agent@dellivery.local");
  const [password, setPassword] = useState("Agent@123!");
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);

  async function handleSubmit(e) {
    e.preventDefault();
    setError("");
    setLoading(true);
    try {
      const data = await apiFetch(
        "/api/auth/login",
        {
          method: "POST",
          body: JSON.stringify({ email, password }),
        },
        { auth: false }
      );
      saveAuth(data);
      router.push("/ops");
    } catch (err) {
      setError(err.message || "Sign in failed. Check your email and password.");
    } finally {
      setLoading(false);
    }
  }

  return (
    <div className="flex min-h-screen items-center justify-center bg-[#F8FAFC] px-4 py-10">
      <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-8">
        <Link href="/" className="inline-flex items-center gap-2.5">
          <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-blue-600 text-white">
            <ShieldCheck className="h-5 w-5" aria-hidden="true" />
          </div>
          <span className="text-sm font-semibold tracking-tight text-slate-900">
            Dellivery NDR Rescue
          </span>
        </Link>

        <h1 className="mt-6 text-2xl font-semibold tracking-tight text-slate-950">
          Sign in to Operations
        </h1>
        <p className="mt-1 text-sm text-slate-600">
          Manage escalated shipments, AI classifications, and rescue outcomes.
        </p>

        <form onSubmit={handleSubmit} className="mt-6 space-y-4">
          <div>
            <label
              htmlFor="login-email"
              className="block text-xs font-medium text-slate-700"
            >
              Work email
            </label>
            <input
              id="login-email"
              type="email"
              autoComplete="email"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              className="mt-1.5 h-10 w-full rounded-lg border border-slate-300 bg-white px-3 text-sm text-slate-900 transition-colors placeholder:text-slate-400 focus:border-blue-600 focus:outline-none focus:ring-2 focus:ring-blue-600/15"
            />
          </div>

          <div>
            <label
              htmlFor="login-password"
              className="block text-xs font-medium text-slate-700"
            >
              Password
            </label>
            <input
              id="login-password"
              type="password"
              autoComplete="current-password"
              required
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              className="mt-1.5 h-10 w-full rounded-lg border border-slate-300 bg-white px-3 text-sm text-slate-900 transition-colors placeholder:text-slate-400 focus:border-blue-600 focus:outline-none focus:ring-2 focus:ring-blue-600/15"
            />
          </div>

          <ErrorBanner message={error} />

          <Button
            type="submit"
            variant="primary"
            size="lg"
            disabled={loading}
            className="w-full"
          >
            {loading ? "Signing in..." : "Sign in"}
            <ArrowRight className="h-4 w-4" aria-hidden="true" />
          </Button>
        </form>

        <div className="mt-6 rounded-xl border border-slate-200 bg-slate-50 p-4">
          <p className="text-xs font-medium text-slate-700">
            Demo accounts (click to fill)
          </p>
          <div className="mt-2.5 grid grid-cols-2 gap-2">
            <button
              type="button"
              onClick={() => {
                setEmail("agent@dellivery.local");
                setPassword("Agent@123!");
              }}
              className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-left transition-colors hover:border-blue-300 hover:bg-blue-50/40"
            >
              <p className="text-xs font-semibold text-slate-900">Ops Agent</p>
              <p className="truncate text-[11px] text-slate-500">
                agent@dellivery.local
              </p>
            </button>
            <button
              type="button"
              onClick={() => {
                setEmail("admin@dellivery.local");
                setPassword("Admin@123!");
              }}
              className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-left transition-colors hover:border-blue-300 hover:bg-blue-50/40"
            >
              <p className="text-xs font-semibold text-slate-900">Admin</p>
              <p className="truncate text-[11px] text-slate-500">
                admin@dellivery.local
              </p>
            </button>
          </div>
        </div>

        <p className="mt-5 text-center text-xs text-slate-600">
          Testing customer messages?{" "}
          <Link
            href="/simulator"
            className="font-semibold text-blue-600 hover:underline"
          >
            Open Simulator
          </Link>
        </p>
      </div>
    </div>
  );
}
