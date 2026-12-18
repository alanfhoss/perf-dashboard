import { useMemo, useState } from 'react'
import { formatNumber } from '../series'

const COLUMNS = [
  { key: 'workload', label: 'Service', format: (v) => v ?? '—' },
  { key: 'rps', label: 'RPS', format: (v) => formatNumber(v, 2) },
  { key: 'errorPct', label: 'Errors %', format: (v) => formatNumber(v, 2) },
  { key: 'p95Ms', label: 'p95 (ms)', format: (v) => formatNumber(v, 1) },
]

/** Sorts nulls last regardless of direction, so missing data never tops the table. */
function compare(a, b, key, dir) {
  const av = a[key]
  const bv = b[key]
  if (av == null && bv == null) return 0
  if (av == null) return 1
  if (bv == null) return -1
  const diff = typeof av === 'string' ? av.localeCompare(bv) : av - bv
  return dir * diff
}

export default function ServicesTable({ services }) {
  const [sort, setSort] = useState({ key: 'rps', dir: -1 })

  const rows = useMemo(
    () => [...services].sort((a, b) => compare(a, b, sort.key, sort.dir)),
    [services, sort],
  )

  const toggle = (key) =>
    setSort((prev) =>
      prev.key === key
        ? { key, dir: -prev.dir }
        : { key, dir: key === 'workload' ? 1 : -1 },
    )

  return (
    <section className="panel">
      <h2>Services</h2>
      {rows.length === 0 ? (
        <p className="empty">No services found in this namespace.</p>
      ) : (
        <table>
          <thead>
            <tr>
              {COLUMNS.map((col) => (
                <th key={col.key}>
                  <button type="button" className="sort" onClick={() => toggle(col.key)}>
                    {col.label}
                    {sort.key === col.key ? (sort.dir === 1 ? ' ▲' : ' ▼') : ''}
                  </button>
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.workload}>
                {COLUMNS.map((col) => (
                  <td key={col.key}>{col.format(row[col.key])}</td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  )
}
