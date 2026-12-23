import { AlertCircle, Inbox } from "lucide-react";

export function Button({
  variant = "secondary",
  size = "md",
  className = "",
  type = "button",
  ...props
}) {
  const base =
    "inline-flex items-center justify-center gap-1.5 rounded-md border font-medium transition-colors duration-150 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-900 focus-visible:ring-offset-1 disabled:pointer-events-none disabled:opacity-45 whitespace-nowrap";

  const variants = {
    primary:
      "border-blue-600 bg-blue-600 text-white hover:bg-blue-700 hover:border-blue-700",
    secondary:
      "border-zinc-200 bg-white text-zinc-900 hover:border-zinc-400 hover:bg-zinc-50",
    danger:
      "border-rose-600 bg-rose-600 text-white hover:bg-rose-700 hover:border-rose-700",
    success:
      "border-emerald-600 bg-emerald-600 text-white hover:bg-emerald-700 hover:border-emerald-700",
    ghost:
      "border-transparent bg-transparent text-zinc-600 hover:bg-zinc-100 hover:text-zinc-950",
    accent:
      "border-amber-600 bg-amber-600 text-white hover:bg-amber-700 hover:border-amber-700",
  };

  const sizes = {
    sm: "h-8 px-3 text-xs",
    md: "h-9 px-3.5 text-sm",
    lg: "h-11 px-5 text-sm",
  };

  return (
    <button
      type={type}
      className={`${base} ${variants[variant] || variants.secondary} ${
        sizes[size] || sizes.md
      } ${className}`}
      {...props}
    />
  );
}

export function StatusPill({ children, className = "" }) {
  return (
    <span
      className={`inline-flex shrink-0 items-center whitespace-nowrap rounded border px-2 py-0.5 text-[11px] font-medium leading-4 ${className}`}
    >
      {children}
    </span>
  );
}

export function ErrorBanner({ message, onRetry }) {
  if (!message) return null;
  return (
    <div
      role="alert"
      className="flex flex-wrap items-center justify-between gap-3 rounded-md border border-rose-300 bg-white px-4 py-3 text-sm text-rose-800"
    >
      <div className="flex items-center gap-2">
        <AlertCircle className="h-4 w-4 shrink-0 text-rose-600" aria-hidden="true" />
        <span>{message}</span>
      </div>
      {onRetry && (
        <Button size="sm" variant="secondary" onClick={onRetry}>
          Try again
        </Button>
      )}
    </div>
  );
}

export function EmptyState({ title, description, action }) {
  return (
    <div className="flex flex-col items-center justify-center rounded-md border border-dashed border-zinc-300 bg-white px-6 py-12 text-center">
      <div className="flex h-9 w-9 items-center justify-center rounded-md border border-zinc-200 bg-white text-zinc-500">
        <Inbox className="h-4 w-4" aria-hidden="true" />
      </div>
      <h3 className="mt-3 text-sm font-medium text-zinc-950">{title}</h3>
      {description && (
        <p className="mt-1 max-w-sm text-xs text-zinc-600">{description}</p>
      )}
      {action && <div className="mt-4">{action}</div>}
    </div>
  );
}

export function SkeletonRows({ rows = 5, cols = 6 }) {
  return (
    <>
      {Array.from({ length: rows }).map((_, rIdx) => (
        <tr key={rIdx} className="animate-pulse">
          {Array.from({ length: cols }).map((__, cIdx) => (
            <td key={cIdx} className="px-4 py-3.5">
              <div className="h-3 rounded bg-zinc-100" />
            </td>
          ))}
        </tr>
      ))}
    </>
  );
}

export function SkeletonBlock({ className = "h-24 w-full" }) {
  return (
    <div
      className={`animate-pulse rounded-md border border-zinc-200 bg-zinc-50 ${className}`}
    />
  );
}
