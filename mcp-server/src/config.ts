export interface Config {
  port: number; host: string; token: string; readonlyToken: string | null
  ratePerMin: number; maxBodyBytes: number; toolTimeoutMs: number
}

export function loadConfig(env: NodeJS.ProcessEnv = process.env): Config {
  const token = (env.FORGE_TOKEN ?? '').trim()
  if (token.length < 16) throw new Error('FORGE_TOKEN must be set to at least 16 characters (see .env.example).')
  const ro = (env.FORGE_READONLY_TOKEN ?? '').trim()
  if (ro && ro.length < 16) throw new Error('FORGE_READONLY_TOKEN must be at least 16 characters when set.')
  if (ro && ro === token) throw new Error('FORGE_READONLY_TOKEN must differ from FORGE_TOKEN.')
  const num = (v: string | undefined, d: number) => { const n = Number(v); return Number.isFinite(n) && n > 0 ? n : d }
  return {
    port: Number(env.PORT ?? 8787), host: env.HOST ?? '0.0.0.0', token, readonlyToken: ro || null,
    ratePerMin: num(env.RATE_LIMIT_PER_MIN, 120), maxBodyBytes: num(env.MAX_BODY_MB, 30) * 1024 * 1024,
    toolTimeoutMs: num(env.TOOL_TIMEOUT_SEC, 60) * 1000
  }
}
