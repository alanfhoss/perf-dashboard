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
import { formatTime, toChartRows } from '../series'

/** One line chart of per-node percentages. `series` is the backend's Timeseries list. */
function NodeChart({ title, series }) {
  const { rows, keys } = toChartRows(
    series.map((s) => ({
      key: s.labels.node ?? 'unknown',
      points: s.points,
    })),
  )

  return (
    <div className="chart">
      <h3>{title}</h3>
      {rows.length === 0 ? (
        <p className="empty">No data.</p>
      ) : (
        <ResponsiveContainer width="100%" height={220}>
          <LineChart data={rows}>
            <CartesianGrid strokeDasharray="3 3" stroke="#e5e7eb" />
            <XAxis dataKey="time" tickFormatter={formatTime} />
            <YAxis domain={[0, 100]} unit="%" />
            <Tooltip labelFormatter={formatTime} formatter={(v) => `${Number(v).toFixed(1)}%`} />
            <Legend />
            {keys.map((key) => (
              <Line
                key={key}
                type="monotone"
                dataKey={key}
                dot={false}
                connectNulls
                isAnimationActive={false}
              />
            ))}
          </LineChart>
        </ResponsiveContainer>
      )}
    </div>
  )
}

export default function NodesPanel({ nodeCpu, nodeMem }) {
  return (
    <section className="panel">
      <h2>Nodes</h2>
      <div className="charts-row">
        <NodeChart title="CPU %" series={nodeCpu} />
        <NodeChart title="Memory %" series={nodeMem} />
      </div>
    </section>
  )
}
