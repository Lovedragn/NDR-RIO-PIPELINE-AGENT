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
      <div className="flex h-16 items-center justify-between border-b border-slate-200 px-5">
        <Link href="/ops" className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-blue-600 text-white">
            <ShieldCheck className="h-4.5 w-4.5" aria-hidden="true" />
          </div>
          <div className="leading-tight">
            <p className="text-sm font-semibold tracking-tight text-slate-900">
              Dellivery NDR
            </p>
            <p className="text-[11px] text-slate-500">Rescue Operations</p>
          </div>
        </Link>
        <button
          type="button"
          onClick={() => setMobileOpen(false)}
          aria-label="Close navigation menu"
          className="rounded-md p-1.5 text-slate-500 hover:bg-slate-200 lg:hidden"
        >
          <X className="h-4 w-4" aria-hidden="true" />
        </button>
      </div>

      <nav aria-label="Primary navigation" className="flex-1 space-y-1 p-3">
        {NAV_ITEMS.map(({ href, label, icon: Icon }) => {
          const active =
            href === "/ops" ? pathname === "/ops" : pathname.startsWith(href);
          return (
            <Link
              key={href}
              href={href}
              aria-current={active ? "page" : undefined}
              className={`flex items-center gap-2.5 rounded-lg px-3 py-2 text-sm font-medium transition-colors duration-150 ${
                active
                  ? "bg-white text-blue-700 ring-1 ring-slate-200"
                  : "text-slate-600 hover:bg-slate-200/60 hover:text-slate-900"
              }`}
            >
              <Icon
                className={`h-4 w-4 shrink-0 ${
                  active ? "text-blue-600" : "text-slate-500"
                }`}
                aria-hidden="true"
              />
              {label}
            </Link>
          );
        })}
      </nav>

      <div className="space-y-3 border-t border-slate-200 p-4">
        {health && (
          <div className="rounded-lg border border-slate-200 bg-white p-3 text-xs">
            <div className="flex items-center justify-between text-slate-600">
              <span>TMS mode</span>
              <span className="inline-flex items-center gap-1.5 font-medium text-slate-900">
                <span
                  className={`h-1.5 w-1.5 rounded-full ${
                    health.tmsMode === "LIVE" ? "bg-emerald-500" : "bg-amber-500"
                  }`}
                />
                {health.tmsMode} ({health.tmsAvailableQuotaPerMin}/m)
              </span>
            </div>
            <div className="mt-1.5 flex items-center justify-between text-slate-600">
              <span>AI router</span>
              <span className="font-medium text-slate-900">
                {health.geminiMode === "LIVE" ? "Gemini live" : "Rules fallback"}
              </span>
            </div>
          </div>
        )}

        {user && (
          <div className="flex items-center justify-between gap-2 pt-1">
            <div className="min-w-0">
              <p className="truncate text-xs font-semibold text-slate-900">
                {user.fullName}
              </p>
              <p className="truncate text-[11px] text-slate-500">
                {user.role === "ADMIN" ? "Admin" : "Ops Agent"}
              </p>
            </div>
            <button
              type="button"
              onClick={handleLogout}
              aria-label="Sign out"
              title="Sign out"
              className="rounded-md p-2 text-slate-500 transition-colors hover:bg-slate-200 hover:text-slate-900"
            >
              <LogOut className="h-4 w-4" aria-hidden="true" />
            </button>
          </div>
        )}
      </div>
    </>
  );

  return (
    <div className="min-h-screen bg-[#F8FAFC]">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-lg focus:bg-blue-600 focus:px-3 focus:py-2 focus:text-sm focus:font-medium focus:text-white"
      >
        Skip to content
      </a>

      {/* Desktop sidebar */}
      <aside className="fixed inset-y-0 left-0 z-20 hidden w-60 flex-col border-r border-slate-200 bg-[#F1F5F9] lg:flex">
        {sidebarContent}
      </aside>

      {/* Mobile slide-over drawer */}
      {mobileOpen && (
        <div className="fixed inset-0 z-40 lg:hidden">
          <div
            className="fixed inset-0 bg-slate-900/40"
            onClick={() => setMobileOpen(false)}
            aria-hidden="true"
          />
          <aside className="fixed inset-y-0 left-0 flex w-64 flex-col border-r border-slate-200 bg-[#F1F5F9] shadow-xl">
            {sidebarContent}
          </aside>
        </div>
      )}

      <div className="flex min-h-screen flex-col lg:pl-60">
        <header className="sticky top-0 z-10 flex min-h-16 flex-wrap items-center justify-between gap-3 border-b border-slate-200 bg-white px-4 py-3 sm:px-6 lg:px-8">
          <div className="flex min-w-0 items-center gap-3">
            <button
              type="button"
              onClick={() => setMobileOpen(true)}
              aria-label="Open navigation menu"
              className="inline-flex h-9 w-9 items-center justify-center rounded-lg border border-slate-200 text-slate-700 hover:bg-slate-50 lg:hidden"
            >
              <Menu className="h-4 w-4" aria-hidden="true" />
            </button>
            <div className="min-w-0">
              <h1 className="truncate text-lg font-semibold tracking-tight text-slate-900">
                {title}
              </h1>
              {subtitle && (
                <p className="truncate text-xs text-slate-600">{subtitle}</p>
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
