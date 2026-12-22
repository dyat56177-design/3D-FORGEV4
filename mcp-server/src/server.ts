import http from 'node:http'
import { z } from 'zod'
import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js'
import { StreamableHTTPServerTransport } from '@modelcontextprotocol/sdk/server/streamableHttp.js'
import type { Config } from './config.js'
import { Bridge } from './bridge.js'
import { TOOLS } from './tools.js'
import { RateLimiter, extractToken, parseRoute, redact, scopeOf, type Scope } from './auth.js'

function buildMcp(bridge: Bridge, scope: Scope) {
  const server = new McpServer({ name: 'forge3d-studio', version: '1.0.0' })
  for (const t of TOOLS) {
    if (scope === 'read' && !t.readOnly) continue
    server.registerTool(t.name, { description: t.description, inputSchema: t.shape }, async (args: Record<string, unknown>) => {
      try {
        const result = await bridge.call(t.name, args)
        const ok = result?.ok !== false
        return { content: [{ type: 'text' as const, text: JSON.stringify(result) }], isError: !ok }
      } catch (e) {
        return { content: [{ type: 'text' as const, text: JSON.stringify({ ok: false, error: (e as Error).message }) }], isError: true }
      }
    })
  }
  return server
}

function send(res: http.ServerResponse, status: number, body: unknown, headers: Record<string, string> = {}) {
  res.writeHead(status, { 'Content-Type': 'application/json', ...headers }); res.end(JSON.stringify(body))
}

async function readBody(req: http.IncomingMessage, max: number): Promise<unknown> {
  const chunks: Buffer[] = []; let n = 0
  for await (const c of req) { n += (c as Buffer).length; if (n > max) throw Object.assign(new Error('Request body too large'), { status: 413 }); chunks.push(c as Buffer) }
  if (!n) return undefined
  try { return JSON.parse(Buffer.concat(chunks).toString('utf8')) } catch { throw Object.assign(new Error('Invalid JSON'), { status: 400 }) }
}

export function createApp(cfg: Config, log: (m: string) => void = () => {}) {
  const bridge = new Bridge(cfg.toolTimeoutMs)
  const limiter = new RateLimiter(cfg.ratePerMin)

  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url ?? '/', 'http://localhost'); const route = parseRoute(url)
    log(`${req.method} ${redact(req.url ?? '/')}`)
    res.setHeader('Access-Control-Allow-Origin', '*')
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization, X-API-Key, Mcp-Session-Id, Mcp-Protocol-Version')
    res.setHeader('Access-Control-Allow-Methods', 'POST, GET, DELETE, OPTIONS')
    if (req.method === 'OPTIONS') { res.writeHead(204); res.end(); return }
    if (route.kind === 'health') return send(res, 200, { ok: true, app_connected: bridge.connected, app: bridge.info })
    if (route.kind !== 'mcp') return send(res, 404, { error: 'Not found. Use /mcp or /t/<token>/mcp' })

    const found = extractToken(req, url, route)
    const scope = found ? scopeOf(cfg, found.token) : null
    if (!found || !scope) return send(res, 401, { error: 'Unauthorized' }, { 'WWW-Authenticate': 'Bearer realm="forge3d"' })
    const wait = limiter.check(`${found.token}|${req.socket.remoteAddress}`)
    if (wait) return send(res, 429, { error: 'Rate limit exceeded' }, { 'Retry-After': String(wait) })
    if (req.method !== 'POST') return send(res, 405, { jsonrpc: '2.0', error: { code: -32000, message: 'Method not allowed. This server is stateless: use POST.' }, id: null }, { Allow: 'POST' })

    try {
      const body = await readBody(req, cfg.maxBodyBytes)
      const mcp = buildMcp(bridge, scope)
      const transport = new StreamableHTTPServerTransport({ sessionIdGenerator: undefined, enableJsonResponse: true })
      res.on('close', () => { transport.close(); mcp.close() })
      await mcp.connect(transport)
      await transport.handleRequest(req, res, body)
    } catch (e: any) {
      if (!res.headersSent) send(res, e.status ?? 500, { jsonrpc: '2.0', error: { code: -32603, message: e.status ? e.message : 'Internal server error' }, id: null })
    }
  })

  server.on('upgrade', (req, socket, head) => {
    const url = new URL(req.url ?? '/', 'http://localhost'); const route = parseRoute(url)
    const found = route.kind === 'bridge' ? extractToken(req, url, route) : null
    if (!found || scopeOf(cfg, found.token) !== 'full') { socket.write('HTTP/1.1 401 Unauthorized\r\nConnection: close\r\n\r\n'); socket.destroy(); return }
    log(`bridge connected via ${found.source}`)
    bridge.accept(req, socket, head)
  })

  return { server, bridge, close: () => new Promise<void>(r => { bridge.close(); server.closeAllConnections?.(); server.close(() => r()) }) }
}
