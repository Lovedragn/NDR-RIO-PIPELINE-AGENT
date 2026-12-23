"use client";

import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  Legend,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";

const TOOLTIP_STYLE = {
  backgroundColor: "#ffffff",
  border: "1px solid #e4e4e7",
  borderRadius: "6px",
  boxShadow: "0 1px 2px 0 rgba(0, 0, 0, 0.04)",
  fontSize: "12px",
  color: "#09090b",
};

export function DistributionBarChart({ data, barColor = "#2563eb", height = 240 }) {
  if (!data || data.length === 0) {
    return (
      <div className="flex h-40 items-center justify-center text-xs text-zinc-500">
        No chart data yet.
      </div>
    );
  }

  return (
    <div style={{ width: "100%", height }}>
      <ResponsiveContainer width="100%" height="100%">
        <BarChart
          data={data}
          layout="vertical"
          margin={{ top: 4, right: 16, left: 8, bottom: 4 }}
        >
          <CartesianGrid horizontal={false} stroke="#f4f4f5" />
          <XAxis
            type="number"
            allowDecimals={false}
            tick={{ fill: "#71717a", fontSize: 11 }}
            axisLine={{ stroke: "#e4e4e7" }}
            tickLine={false}
          />
          <YAxis
            type="category"
            dataKey="name"
            width={132}
            tick={{ fill: "#3f3f46", fontSize: 11 }}
            axisLine={false}
            tickLine={false}
          />
          <Tooltip
            cursor={{ fill: "#fafafa" }}
            contentStyle={TOOLTIP_STYLE}
            formatter={(val, _name, item) => [
              `${val} (${item.payload.pct}%)`,
              "Shipments",
            ]}
          />
          <Bar dataKey="count" radius={[0, 4, 4, 0]} maxBarSize={22}>
            {data.map((entry, idx) => (
              <Cell key={entry.name || idx} fill={barColor} />
            ))}
          </Bar>
        </BarChart>
      </ResponsiveContainer>
    </div>
  );
}

export function BrandRescueChart({ rows, height = 260 }) {
  if (!rows || rows.length === 0) {
    return (
      <div className="flex h-40 items-center justify-center text-xs text-zinc-500">
        No brand performance data yet.
      </div>
    );
  }

  return (
    <div style={{ width: "100%", height }}>
      <ResponsiveContainer width="100%" height="100%">
        <BarChart
          data={rows}
          margin={{ top: 8, right: 16, left: 0, bottom: 4 }}
        >
          <CartesianGrid vertical={false} stroke="#f4f4f5" />
          <XAxis
            dataKey="brand"
            tick={{ fill: "#3f3f46", fontSize: 12 }}
            axisLine={{ stroke: "#e4e4e7" }}
            tickLine={false}
          />
          <YAxis
            allowDecimals={false}
            tick={{ fill: "#71717a", fontSize: 11 }}
            axisLine={false}
            tickLine={false}
          />
          <Tooltip cursor={{ fill: "#fafafa" }} contentStyle={TOOLTIP_STYLE} />
          <Legend
            wrapperStyle={{ fontSize: "12px", paddingTop: "8px" }}
            iconType="square"
            iconSize={10}
          />
          <Bar
            dataKey="totalNdr"
            name="Total NDR"
            fill="#94a3b8"
            radius={[4, 4, 0, 0]}
            maxBarSize={28}
          />
          <Bar
            dataKey="rescued"
            name="Rescued"
            fill="#059669"
            radius={[4, 4, 0, 0]}
            maxBarSize={28}
          />
          <Bar
            dataKey="rtoConfirmed"
            name="RTO confirmed"
            fill="#e11d48"
            radius={[4, 4, 0, 0]}
            maxBarSize={28}
          />
        </BarChart>
      </ResponsiveContainer>
    </div>
  );
}
