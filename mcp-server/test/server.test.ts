import { readFileSync } from 'node:fs'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { WebSocket } from 'ws'
import type { AddressInfo } from 'node:net'
import { Client } from '@modelcontextprotocol/sdk/client/index.js'
import { StreamableHTTPClientTransport } from '@modelcontextprotocol/sdk/client/streamableHttp.js'
import { createApp } from '../src/server.js'
import { redact } from '../src/auth.js'
import { TOOLS } from '../src/tools.js'
import type { Config } from '../src/config.js'

const TOKEN = 'full-token-0123456789abcdef'
const RO = 'readonly-token-0123456789ab'
const cfg = (over: Partial<Config> = {}): Config => ({ port: 0, host: '127.0.0.1', token: TOKEN, readonlyToken: RO, ratePerMin: 1000, maxBodyBytes: 1e6, toolTimeoutMs: 2000, ...over })

let app: ReturnType<typeof createApp>; let base = ''; let fake: WebSocket | null = null; const received: any[] = []

async function start(over: Partial<Config> = {}) {
  app = createApp(cfg(over)); await new Promise<void>(r => app.server.listen(0, '127.0.0.1', r))
  base = `127.0.0.1:${(app.server.address() as AddressInfo).port}`
}
/** Pretends to be the Android app: records calls and answers like the real dispatcher would. */
async function connectApp(token = TOKEN, how: 'header' | 'query' | 'path' = 'header') {
  const url = how === 'query' ? `ws://${base}/bridge?token=${token}` : how === 'path' ? `ws://${base}/t/${token}/bridge` : `ws://${base}/bridge`
  fake = new WebSocket(url, how === 'header' ? { headers: { Authorization: `Bearer ${token}` } } : undefined)
  fake.on('message', d => { const m = JSON.parse(d.toString()); if (!m.tool) return; received.push(m); fake!.send(JSON.stringify({ id: m.id, result: { ok: true, echo: m.tool, args: m.args } })) })
  await new Promise<void>((res, rej) => { fake!.on('open', () => res()); fake!.on('error', rej) })
}
const client = async (url: string, headers?: Record<string, string>) => {
  const c = new Client({ name: 't', version: '1' }); await c.connect(new StreamableHTTPClientTransport(new URL(url), { requestInit: headers ? { headers } : undefined })); return c
}

beforeEach(() => { received.length = 0 })
afterEach(async () => { fake?.close(); fake = null; await app.close() })

describe('token transport (header + fallbacks for clients that cannot send headers)', () => {
  beforeEach(async () => { await start(); await connectApp() })
  const call = async (c: Client) => JSON.parse(((await c.callTool({ name: 'create_primitive', arguments: { type: 'cube', position: [0, 1, 0] } })).content as any)[0].text)

  it('Authorization: Bearer', async () => { const r = await call(await client(`http://${base}/mcp`, { Authorization: `Bearer ${TOKEN}` })); expect(r.echo).toBe('create_primitive') })
  it('X-API-Key header', async () => { const r = await call(await client(`http://${base}/mcp`, { 'X-API-Key': TOKEN })); expect(r.ok).toBe(true) })
  it('token in URL path /t/<token>/mcp', async () => { const r = await call(await client(`http://${base}/t/${TOKEN}/mcp`)); expect(r.args.position).toEqual([0, 1, 0]) })
  it('token in query ?token=', async () => { const r = await call(await client(`http://${base}/mcp?token=${TOKEN}`)); expect(r.ok).toBe(true) })
  it('rejects missing and wrong tokens on every transport', async () => {
    for (const u of ['/mcp', '/t/nope-nope-nope-nope/mcp', '/mcp?token=wrong']) {
      const r = await fetch(`http://${base}${u}`, { method: 'POST', headers: { 'Content-Type': 'application/json', Accept: 'application/json, text/event-stream' }, body: '{}' })
      expect(r.status).toBe(401)
    }
  })
  it('the app bridge also accepts header, path and query tokens, and rejects bad ones', async () => {
    fake!.close(); await connectApp(TOKEN, 'query'); await connectApp(TOKEN, 'path')
    await expect(connectApp('bad-token-bad-token-bad', 'query')).rejects.toBeTruthy()
    await connectApp()
    expect((await (await fetch(`http://${base}/health`)).json()).app_connected).toBe(true)
  })
  it('redacts tokens from logs', () => {
    expect(redact(`/t/${TOKEN}/mcp`)).toBe('/t/***/mcp'); expect(redact('/mcp?a=1&token=abc')).toBe('/mcp?a=1&token=***')
  })
})

describe('tools', () => {
  beforeEach(async () => { await start(); await connectApp() })
  it('registers exactly the tools the app implements', () => {
    const kt = (f: string) => readFileSync(new URL(`../../core/src/main/kotlin/forge3d/core/${f}`, import.meta.url), 'utf8')
    const base = [...kt('Tools.kt').split('val NAMES = listOf(')[1].split('+ AdvancedTools.NAMES')[0].matchAll(/"([a-z_]+)"/g)].map(m => m[1])
    const adv = [...kt('AdvancedTools.kt').split('val NAMES = (')[1].split(".split(' ')")[0].matchAll(/"([a-z_ ]+)"/g)].map(m => m[1]).join('').trim().split(/\s+/)
    expect(TOOLS.map(t => t.name).sort()).toEqual([...base, ...adv].sort())
    expect([base.length, adv.length]).toEqual([38, 48])
  })
  it('forwards an advanced tool to the app and rejects unsafe values', async () => {
    const c = await client(`http://${base}/mcp`, { Authorization: `Bearer ${TOKEN}` })
    const ok: any = await c.callTool({ name: 'create_bezier_curve', arguments: { points: [[0, 0, 0], [1, 1, 0]] } })
    expect(JSON.parse(ok.content[0].text).echo).toBe('create_bezier_curve')
    const before = received.length
    for (const [name, args] of [['voxel_remesh', { object_id: 'a', resolution: 5000 }], ['sculpt_mesh', { object_id: 'a', stroke: [] }], ['generate_chain', { links: 1e9 }]] as const) {
      let failed = false
      try { const r: any = await c.callTool({ name, arguments: args }); failed = !!r.isError } catch { failed = true }
      expect(failed, name).toBe(true)
    }
    expect(received.length).toBe(before)
  })
  it('lists the Forge3D tools', async () => {
    const c = await client(`http://${base}/mcp`, { Authorization: `Bearer ${TOKEN}` }); const names = (await c.listTools()).tools.map(t => t.name)
    for (const n of ['bevel_mesh', 'loop_cut_mesh', 'bisect_mesh', 'symmetrize_mesh', 'cleanup_mesh', 'inspect_scene', 'create_primitive', 'extrude_mesh', 'boolean_mesh', 'create_material', 'import_texture', 'unwrap_uv', 'save_project', 'export_project']) expect(names).toContain(n)
    expect(names.length).toBe(TOOLS.length)
  })
  it('validates input before the app is bothered', async () => {
    const c = await client(`http://${base}/mcp`, { Authorization: `Bearer ${TOKEN}` })
    const bad: [string, any][] = [['transform_object', { object_id: 'a', position: [1, 2] }], ['create_primitive', { type: 'teapot' }], ['extrude_mesh', { object_id: 'a', distance: 1e9 }],
      ['change_object_color', { object_id: 'a', color: 'red' }], ['create_primitive', { type: 'cube', segments: 100000 }], ['bevel_mesh', { object_id: 'a', width: -1 }], ['bevel_mesh', { object_id: 'a', width: 0.1, edges: [[1]] }], ['loop_cut_mesh', { object_id: 'a', edge: [0, 1, 2] }], ['create_primitive', { type: 'custom_lathe', profile: [[1]] }]]
    for (const [name, args] of bad) {
      let failed = false
      try { const r: any = await c.callTool({ name, arguments: args }); failed = !!r.isError } catch { failed = true }
      expect(failed, name).toBe(true)
    }
    expect(received.length).toBe(0)
  })
  it('surfaces app-side errors as tool errors', async () => {
    fake!.removeAllListeners('message'); fake!.on('message', d => { const m = JSON.parse(d.toString()); fake!.send(JSON.stringify({ id: m.id, result: { ok: false, error: 'Object not found' } })) })
    const c = await client(`http://${base}/mcp`, { Authorization: `Bearer ${TOKEN}` }); const r: any = await c.callTool({ name: 'delete_object', arguments: { object_id: 'zzz' } })
    expect(r.isError).toBe(true); expect(r.content[0].text).toContain('Object not found')
  })
})

describe('permissions, limits and availability', () => {
  it('read-only token only sees read tools', async () => {
    await start(); await connectApp()
    const c = await client(`http://${base}/t/${RO}/mcp`); const names = (await c.listTools()).tools.map(t => t.name)
    expect(names.sort()).toEqual(TOOLS.filter(t => t.readOnly).map(t => t.name).sort())
    let blocked = false; try { const r: any = await c.callTool({ name: 'delete_object', arguments: { object_id: 'a' } }); blocked = !!r.isError } catch { blocked = true }
    expect(blocked).toBe(true); expect(received.length).toBe(0)
    const ok: any = await c.callTool({ name: 'inspect_scene', arguments: {} }); expect(ok.isError).toBeFalsy()
  })
  it('rate limits per token', async () => {
    await start({ ratePerMin: 3 }); const post = () => fetch(`http://${base}/mcp?token=${TOKEN}`, { method: 'POST', headers: { 'Content-Type': 'application/json', Accept: 'application/json, text/event-stream' }, body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'ping' }) })
    const codes: number[] = []; for (let i = 0; i < 5; i++) codes.push((await post()).status)
    expect(codes.filter(c => c === 429).length).toBe(2)
  })
  it('explains when the app is offline', async () => {
    await start(); const c = await client(`http://${base}/mcp`, { 'X-API-Key': TOKEN })
    const r: any = await c.callTool({ name: 'inspect_scene', arguments: {} }); expect(r.isError).toBe(true); expect(r.content[0].text).toContain('not connected')
  })
  it('times out when the app never answers', async () => {
    await start({ toolTimeoutMs: 300 }); await connectApp(); fake!.removeAllListeners('message')
    const c = await client(`http://${base}/mcp`, { 'X-API-Key': TOKEN }); const r: any = await c.callTool({ name: 'inspect_scene', arguments: {} })
    expect(r.isError).toBe(true); expect(r.content[0].text).toContain('did not answer')
  })
  it('rejects oversized bodies', async () => {
    await start({ maxBodyBytes: 100 }); const r = await fetch(`http://${base}/mcp?token=${TOKEN}`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ x: 'a'.repeat(500) }) })
    expect(r.status).toBe(413)
  })
})
