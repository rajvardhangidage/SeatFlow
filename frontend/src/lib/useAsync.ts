import { useCallback, useEffect, useRef, useState } from 'react'

export interface AsyncState<T> {
  data: T | null
  error: string | null
  loading: boolean
  reload: () => void
}

/** Runs a loader when the component appears (and when deps change). Ignores answers that arrive late. */
export function useAsync<T>(loader: () => Promise<T>, deps: unknown[], pollMs?: number): AsyncState<T> {
  const [data, setData] = useState<T | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  const [tick, setTick] = useState(0)
  const loaderRef = useRef(loader)
  loaderRef.current = loader

  useEffect(() => {
    let current = true
    const run = (first: boolean) => {
      if (first) setLoading(true)
      loaderRef.current()
        .then((d) => {
          if (current) {
            setData(d)
            setError(null)
          }
        })
        .catch((e: unknown) => {
          if (current) setError(e instanceof Error ? e.message : 'Something went wrong')
        })
        .finally(() => {
          if (current && first) setLoading(false)
        })
    }
    run(true)
    const timer = pollMs ? setInterval(() => run(false), pollMs) : undefined
    return () => {
      current = false
      if (timer) clearInterval(timer)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, tick, pollMs])

  const reload = useCallback(() => setTick((t) => t + 1), [])
  return { data, error, loading, reload }
}
