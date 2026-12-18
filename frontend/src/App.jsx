import { useEffect, useState } from 'react'
import GatewayPanel from './components/GatewayPanel'
import NodesPanel from './components/NodesPanel'
import ServicesTable from './components/ServicesTable'
import { useNamespaces, useOverview } from './useDashboardData'
import './App.css'

const RANGES = ['15m', '1h', '6h']

export default function App() {
  const { namespaces, error: namespaceError } = useNamespaces()
  const [namespace, setNamespace] = useState('')
  const [range, setRange] = useState('15m')
  const { data, error: overviewError } = useOverview(namespace, range)

  // Pick the first namespace once the list arrives.
  useEffect(() => {
    if (!namespace && namespaces.length > 0) setNamespace(namespaces[0])
  }, [namespaces, namespace])

  const error = namespaceError || overviewError

  return (
    <main className="app">
      <header className="topbar">
        <h1>Performance dashboard</h1>
        <label>
          Namespace
          <select value={namespace} onChange={(e) => setNamespace(e.target.value)}>
            {namespaces.map((ns) => (
              <option key={ns} value={ns}>
                {ns}
              </option>
            ))}
          </select>
        </label>
        <label>
          Range
          <select value={range} onChange={(e) => setRange(e.target.value)}>
            {RANGES.map((r) => (
              <option key={r} value={r}>
                {r}
              </option>
            ))}
          </select>
        </label>
        <span className="refresh">Refreshes every 15s</span>
      </header>

      {error && <div className="error">Could not load metrics: {error}</div>}

      {data ? (
        <>
          <GatewayPanel series={data.gatewayRps} />
          <ServicesTable services={data.services} />
          <NodesPanel nodeCpu={data.nodeCpu} nodeMem={data.nodeMem} />
        </>
      ) : (
        !error && <p className="empty">Loading…</p>
      )}
    </main>
  )
}
