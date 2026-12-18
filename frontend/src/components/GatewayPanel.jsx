import {
  CartesianGrid,
  Legend,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import { formatTime, groupSum, statusClass, toChartRows } from '../series'

const CLASS_COLORS = {
  '2xx': '#16a34a',
  '3xx': '#2563eb',
  '4xx': '#f59e0b',
  '5xx': '#dc2626',
  unknown: '#6b7280',
}

export default function GatewayPanel({ series }) {
  // The backend groups gateway RPS by response_code, so split it into status classes.
  const byClass = groupSum(series, (labels) => statusClass(labels.response_code))
  const { rows, keys } = toChartRows(byClass)

  return (
    <section className="panel">
      <h2>Gateway requests per second</h2>
      {rows.length === 0 ? (
        <p className="empty">No gateway traffic in this window.</p>
      ) : (
        <ResponsiveContainer width="100%" height={260}>
          <LineChart data={rows}>
            <CartesianGrid strokeDasharray="3 3" stroke="#e5e7eb" />
            <XAxis dataKey="time" tickFormatter={formatTime} />
            <YAxis />
            <Tooltip labelFormatter={formatTime} />
            <Legend />
            {keys.map((key) => (
              <Line
                key={key}
                type="monotone"
                dataKey={key}
                stroke={CLASS_COLORS[key] ?? CLASS_COLORS.unknown}
                dot={false}
                connectNulls
                isAnimationActive={false}
              />
            ))}
          </LineChart>
        </ResponsiveContainer>
      )}
    </section>
  )
}
