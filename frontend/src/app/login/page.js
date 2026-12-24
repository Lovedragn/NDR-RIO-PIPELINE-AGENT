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
    <div className="flex min-h-screen items-center justify-center bg-white px-4 py-10 text-zinc-950">
      <div className="w-full max-w-md border border-zinc-200 bg-white">
        <div className="border-b border-zinc-200 px-8 py-6">
          <Link href="/" className="inline-flex items-center gap-2.5">
            <div className="flex h-7 w-7 items-center justify-center rounded border border-zinc-950 bg-zinc-950 text-white">
              <ShieldCheck className="h-4 w-4" aria-hidden="true" />
            </div>
            <span className="text-sm font-semibold tracking-tight text-zinc-950">
              Dellivery NDR Rescue
            </span>
          </Link>

          <h1 className="mt-5 text-xl font-semibold tracking-[-0.02em] text-zinc-950">
            Sign in to Operations
          </h1>
          <p className="mt-1 text-sm text-zinc-600">
            Manage escalated shipments, AI classifications, and rescue outcomes.
          </p>
        </div>

        <form onSubmit={handleSubmit} className="space-y-4 px-8 py-6">
          <div>
            <label
              htmlFor="login-email"
              className="block text-xs font-medium text-zinc-700"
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
              className="mt-1.5 h-10 w-full rounded-md border border-zinc-300 bg-white px-3 text-sm text-zinc-950 placeholder:text-zinc-400 focus:border-zinc-950 focus:outline-none focus:ring-1 focus:ring-zinc-950"
            />
          </div>

          <div>
            <label
              htmlFor="login-password"
              className="block text-xs font-medium text-zinc-700"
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
              className="mt-1.5 h-10 w-full rounded-md border border-zinc-300 bg-white px-3 text-sm text-zinc-950 placeholder:text-zinc-400 focus:border-zinc-950 focus:outline-none focus:ring-1 focus:ring-zinc-950"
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

        <div className="border-t border-zinc-200 px-8 py-5">
          <p className="text-xs font-medium text-zinc-700">
            Demo accounts (click to fill)
          </p>
          <div className="mt-2.5 grid grid-cols-2 divide-x divide-zinc-200 border border-zinc-200">
            <button
              type="button"
              onClick={() => {
                setEmail("agent@dellivery.local");
                setPassword("Agent@123!");
              }}
              className="bg-white px-3 py-2.5 text-left transition-colors hover:bg-zinc-50"
            >
              <p className="text-xs font-medium text-zinc-950">Ops Agent</p>
              <p className="truncate text-[11px] text-zinc-500">
                agent@dellivery.local
              </p>
            </button>
            <button
              type="button"
              onClick={() => {
                setEmail("admin@dellivery.local");
                setPassword("Admin@123!");
              }}
              className="bg-white px-3 py-2.5 text-left transition-colors hover:bg-zinc-50"
            >
              <p className="text-xs font-medium text-zinc-950">Admin</p>
              <p className="truncate text-[11px] text-zinc-500">
                admin@dellivery.local
              </p>
            </button>
          </div>

          <p className="mt-4 text-center text-xs text-zinc-600">
            Testing customer messages?{" "}
            <Link
              href="/simulator"
              className="font-medium text-zinc-950 underline hover:text-zinc-700"
            >
              Open Simulator
            </Link>
          </p>
        </div>
      </div>
    </div>
  );
}
