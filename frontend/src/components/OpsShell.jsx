"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import {
  BarChart3,
  LayoutDashboard,
  LogOut,
  Menu,
  MessageSquareText,
  PackageSearch,
  ShieldCheck,
  X,
} from "lucide-react";
import { apiFetch, clearAuth, getToken, getUser } from "@/lib/api";

const NAV_ITEMS = [
  { href: "/ops", label: "Overview", icon: LayoutDashboard },
  { href: "/ops/shipments", label: "Shipments", icon: PackageSearch },
  { href: "/ops/analytics", label: "Analytics", icon: BarChart3 },
  { href: "/simulator", label: "Chat Simulator", icon: MessageSquareText },
];

export default function OpsShell({ title, subtitle, actions, children }) {
  const pathname = usePathname();
  const router = useRouter();
  const [user, setUser] = useState(null);
  const [health, setHealth] = useState(null);
  const [mobileOpen, setMobileOpen] = useState(false);

  useEffect(() => {
    const token = getToken();
    if (!token) {
      router.replace("/login");
      return;
    }
    setUser(getUser());
    apiFetch("/api/health", {}, { auth: false })
      .then(setHealth)
      .catch(() => setHealth(null));
  }, [router]);

  useEffect(() => {
    setMobileOpen(false);
  }, [pathname]);

  function handleLogout() {
    clearAuth();
    router.replace("/login");
  }

  const sidebarContent = (
    <>
      <div className="flex h-16 items-center justify-between border-b border-zinc-200 px-5">
        <Link href="/ops" className="flex items-center gap-2.5">
          <div className="flex h-7 w-7 items-center justify-center rounded border border-zinc-950 bg-zinc-950 text-white">
            <ShieldCheck className="h-4 w-4" aria-hidden="true" />
          </div>
          <div className="leading-tight">
            <p className="text-sm font-semibold tracking-tight text-zinc-950">
              Dellivery NDR
            </p>
            <p className="text-[11px] text-zinc-500">Rescue Operations</p>
          </div>
        </Link>
        <button
          type="button"
          onClick={() => setMobileOpen(false)}
          aria-label="Close navigation menu"
          className="rounded border border-zinc-200 p-1.5 text-zinc-600 hover:bg-zinc-50 lg:hidden"
        >
          <X className="h-4 w-4" aria-hidden="true" />
        </button>
      </div>

      <nav aria-label="Primary navigation" className="flex-1 space-y-0.5 p-3">
        {NAV_ITEMS.map(({ href, label, icon: Icon }) => {
          const active =
            href === "/ops" ? pathname === "/ops" : pathname.startsWith(href);
          return (
            <Link
              key={href}
              href={href}
              aria-current={active ? "page" : undefined}
              className={`flex items-center gap-2.5 rounded-md border px-3 py-2 text-sm transition-colors duration-150 ${
                active
                  ? "border-zinc-200 bg-zinc-50 font-medium text-zinc-950"
                  : "border-transparent font-normal text-zinc-600 hover:bg-zinc-50 hover:text-zinc-950"
              }`}
            >
              <Icon
                className={`h-4 w-4 shrink-0 ${
                  active ? "text-zinc-950" : "text-zinc-400"
                }`}
                aria-hidden="true"
              />
              {label}
            </Link>
          );
        })}
      </nav>

      <div className="space-y-3 border-t border-zinc-200 p-4">
        {health && (
          <div className="rounded-md border border-zinc-200 bg-white p-3 text-xs">
            <div className="flex items-center justify-between text-zinc-600">
              <span>TMS mode</span>
              <span className="inline-flex items-center gap-1.5 font-medium text-zinc-950 tabular-nums">
                <span
                  className={`h-1.5 w-1.5 rounded-full ${
                    health.tmsMode === "LIVE" ? "bg-emerald-600" : "bg-amber-500"
                  }`}
                />
                {health.tmsMode} ({health.tmsAvailableQuotaPerMin}/m)
              </span>
            </div>
            <div className="mt-1.5 flex items-center justify-between border-t border-zinc-100 pt-1.5 text-zinc-600">
              <span>AI router</span>
              <span className="font-medium text-zinc-950">
                {health.geminiMode === "LIVE" ? "Gemini live" : "Rules fallback"}
              </span>
            </div>
          </div>
        )}

        {user && (
          <div className="flex items-center justify-between gap-2 pt-0.5">
            <div className="min-w-0">
              <p className="truncate text-xs font-medium text-zinc-950">
                {user.fullName}
              </p>
              <p className="truncate text-[11px] text-zinc-500">
                {user.role === "ADMIN" ? "Admin" : "Ops Agent"}
              </p>
            </div>
            <button
              type="button"
              onClick={handleLogout}
              aria-label="Sign out"
              title="Sign out"
              className="rounded-md border border-transparent p-2 text-zinc-500 transition-colors hover:border-zinc-200 hover:bg-zinc-50 hover:text-zinc-950"
            >
              <LogOut className="h-4 w-4" aria-hidden="true" />
            </button>
          </div>
        )}
      </div>
    </>
  );

  return (
    <div className="min-h-screen bg-white text-zinc-950">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-md focus:bg-zinc-950 focus:px-3 focus:py-2 focus:text-sm focus:font-medium focus:text-white"
      >
        Skip to content
      </a>

      {/* Desktop hairline sidebar */}
      <aside className="fixed inset-y-0 left-0 z-20 hidden w-60 flex-col border-r border-zinc-200 bg-white lg:flex">
        {sidebarContent}
      </aside>

      {/* Mobile slide-over drawer */}
      {mobileOpen && (
        <div className="fixed inset-0 z-40 lg:hidden">
          <div
            className="fixed inset-0 bg-zinc-950/20"
            onClick={() => setMobileOpen(false)}
            aria-hidden="true"
          />
          <aside className="fixed inset-y-0 left-0 flex w-64 flex-col border-r border-zinc-200 bg-white">
            {sidebarContent}
          </aside>
        </div>
      )}

      <div className="flex min-h-screen flex-col lg:pl-60">
        <header className="sticky top-0 z-10 flex min-h-16 flex-wrap items-center justify-between gap-3 border-b border-zinc-200 bg-white px-4 py-3 sm:px-6 lg:px-8">
          <div className="flex min-w-0 items-center gap-3">
            <button
              type="button"
              onClick={() => setMobileOpen(true)}
              aria-label="Open navigation menu"
              className="inline-flex h-9 w-9 items-center justify-center rounded-md border border-zinc-200 bg-white text-zinc-700 hover:bg-zinc-50 lg:hidden"
            >
              <Menu className="h-4 w-4" aria-hidden="true" />
            </button>
            <div className="min-w-0">
              <h1 className="truncate text-lg font-semibold tracking-[-0.02em] text-zinc-950">
                {title}
              </h1>
              {subtitle && (
                <p className="truncate text-xs text-zinc-600">{subtitle}</p>
              )}
            </div>
          </div>
          {actions && (
            <div className="flex flex-wrap items-center gap-2">{actions}</div>
          )}
        </header>

        <main
          id="main-content"
          className="mx-auto w-full max-w-[1440px] flex-1 px-4 py-6 sm:px-6 lg:px-8"
        >
          {children}
        </main>
      </div>
    </div>
  );
}
