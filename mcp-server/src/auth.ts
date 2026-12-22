import { createHash, timingSafeEqual } from 'node:crypto'
import type { IncomingMessage } from 'node:http'
import type { Config } from './config.js'

export type Scope = 'full' | 'read'
export type TokenSource = 'bearer' | 'x-api-key' | 'url-path' | 'url-query'

const digest = (s: string) => createHash('sha256').update(s).digest()
const same = (a: string, b: string) => timingSafeEqual(digest(a), digest(b))

export interface Route { kind: 'mcp' | 'bridge' | 'health' | 'other'; pathToken?: string }

/** Routes: /mcp, /t/<token>/mcp (fallback for clients that cannot send headers), /bridge, /t/<token>/bridge, /health */
export function parseRoute(url: URL): Route {
  const m = /^\/(?:t\/([^/]+)\/)?(mcp|bridge)\/?$/.exec(url.pathname)
  if (m) return { kind: m[2] as 'mcp' | 'bridge', pathToken: m[1] ? decodeURIComponent(m[1]) : undefined }
  if (url.pathname === '/health') return { kind: 'health' }
  return { kind: 'other' }
}

/** Looks for a token in this order: Authorization Bearer, X-API-Key, URL path, ?token= query. */
export function extractToken(req: IncomingMessage, url: URL, route: Route): { token: string; source: TokenSource } | null {
  const auth = req.headers['authorization']
  if (typeof auth === 'string') { const m = /^Bearer\s+(.+)$/i.exec(auth.trim()); if (m) return { token: m[1], source: 'bearer' } }
  const key = req.headers['x-api-key']
  if (typeof key === 'string' && key) return { token: key.trim(), source: 'x-api-key' }
  if (route.pathToken) return { token: route.pathToken, source: 'url-path' }
  const q = url.searchParams.get('token')
  if (q) return { token: q, source: 'url-query' }
  return null
}

export function scopeOf(cfg: Config, token: string): Scope | null {
  if (same(token, cfg.token)) return 'full'
  if (cfg.readonlyToken && same(token, cfg.readonlyToken)) return 'read'
  return null
}

/** Never log secrets that travel in URLs. */
export function redact(pathAndQuery: string): string {
  return pathAndQuery.replace(/(\/t\/)[^/?]+/, '$1***').replace(/([?&](?:token|key)=)[^&]+/gi, '$1***')
}

export class RateLimiter {
  private hits = new Map<string, number[]>()
  constructor(private perMin: number, private now: () => number = Date.now) {}
  /** returns seconds to wait if limited, else 0 */
  check(key: string): number {
    const t = this.now(); const arr = (this.hits.get(key) ?? []).filter(x => t - x < 60_000)
    if (arr.length >= this.perMin) { this.hits.set(key, arr); return Math.max(1, Math.ceil((60_000 - (t - arr[0])) / 1000)) }
    arr.push(t); this.hits.set(key, arr)
    if (this.hits.size > 5000) for (const [k, v] of this.hits) if (!v.some(x => t - x < 60_000)) this.hits.delete(k)
    return 0
  }
}
