import { useEffect, useState } from 'react'

const REFRESH_MS = 15000

/** Loads the namespace list once. */
export function useNamespaces() {
  const [namespaces, setNamespaces] = useState([])
  const [error, setError] = useState(null)

  useEffect(() => {
    let cancelled = false
    fetch('/api/namespaces')
      .then(async (res) => {
        const body = await res.json().catch(() => null)
        if (!res.ok) throw new Error(body?.error || `HTTP ${res.status}`)
        return body
      })
      .then((list) => !cancelled && setNamespaces(list))
      .catch((e) => !cancelled && setError(e.message))
    return () => {
      cancelled = true
    }
  }, [])

  return { namespaces, error }
}

/** Loads /api/overview for a namespace and range, refreshing every 15 seconds. */
export function useOverview(namespace, range) {
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)

  useEffect(() => {
    if (!namespace) return undefined
    let cancelled = false

    const load = async () => {
      try {
        const url = `/api/overview?namespace=${encodeURIComponent(namespace)}&range=${encodeURIComponent(range)}`
        const res = await fetch(url)
        const body = await res.json().catch(() => ({}))
        if (!res.ok) throw new Error(body.error || `HTTP ${res.status}`)
        if (!cancelled) {
          setData(body)
          setError(null)
        }
      } catch (e) {
        if (!cancelled) setError(e.message)
      }
    }

    load()
    const id = setInterval(load, REFRESH_MS)
    return () => {
      cancelled = true
      clearInterval(id)
    }
  }, [namespace, range])

  return { data, error }
}
