/**
 * Helpers for the backend's Timeseries records: {labels, points: [{time, value}]}.
 * Times are epoch seconds; values may be null when Prometheus had no data.
 */

/** Groups series by a key derived from their labels and sums values per timestamp. */
export function groupSum(seriesList, keyOf) {
  const groups = new Map()
  for (const s of seriesList) {
    const key = keyOf(s.labels)
    if (!groups.has(key)) groups.set(key, new Map())
    const byTime = groups.get(key)
    for (const p of s.points) {
      const prev = byTime.get(p.time)
      if (p.value == null) {
        if (prev === undefined) byTime.set(p.time, null)
      } else {
        byTime.set(p.time, (prev ?? 0) + p.value)
      }
    }
  }
  return [...groups].map(([key, byTime]) => ({
    key,
    points: [...byTime]
      .map(([time, value]) => ({ time, value }))
      .sort((a, b) => a.time - b.time),
  }))
}

/**
 * Pivots series into recharts rows: [{time, <key>: value, ...}].
 * Returns the rows and the list of keys, so the caller can draw one line per key.
 */
export function toChartRows(seriesList) {
  const rows = new Map()
  const keys = []
  for (const s of seriesList) {
    keys.push(s.key)
    for (const p of s.points) {
      if (!rows.has(p.time)) rows.set(p.time, { time: p.time })
      rows.get(p.time)[s.key] = p.value
    }
  }
  return {
    rows: [...rows.values()].sort((a, b) => a.time - b.time),
    keys,
  }
}

/** Maps a response code like "503" to its class "5xx". */
export function statusClass(code) {
  return code ? `${String(code)[0]}xx` : 'unknown'
}

export function formatTime(epochSeconds) {
  return new Date(epochSeconds * 1000).toLocaleTimeString([], {
    hour: '2-digit',
    minute: '2-digit',
  })
}

export function formatNumber(value, digits = 1) {
  return value == null ? '—' : value.toFixed(digits)
}
