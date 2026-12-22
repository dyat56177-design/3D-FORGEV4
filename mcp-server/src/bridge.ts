import { randomUUID } from 'node:crypto'
import { WebSocketServer, WebSocket } from 'ws'
import type { IncomingMessage } from 'node:http'
import type { Duplex } from 'node:stream'

type Pending = { resolve: (v: any) => void; reject: (e: Error) => void; timer: NodeJS.Timeout }

/** Holds the WebSocket opened by the Android app. Tool calls are forwarded to it and answered with real editor results. */
export class Bridge {
  private wss = new WebSocketServer({ noServer: true, maxPayload: 40 * 1024 * 1024 })
  private socket: WebSocket | null = null
  private pending = new Map<string, Pending>()
  private beat: NodeJS.Timeout
  info: { app?: string; version?: string } = {}

  constructor(private timeoutMs: number, heartbeatMs = 20_000) {
    this.beat = setInterval(() => {
      const s = this.socket; if (!s) return
      if ((s as any).alive === false) { s.terminate(); return }
      ;(s as any).alive = false; s.ping()
    }, heartbeatMs); this.beat.unref()
  }

  get connected() { return !!this.socket && this.socket.readyState === WebSocket.OPEN }

  accept(req: IncomingMessage, socket: Duplex, head: Buffer) {
    this.wss.handleUpgrade(req, socket, head, ws => {
      if (this.socket) { try { this.socket.close(4000, 'replaced by a newer connection') } catch {} }
      this.socket = ws; (ws as any).alive = true
      ws.on('pong', () => { (ws as any).alive = true })
      ws.on('message', data => this.onMessage(data.toString()))
      ws.on('close', () => { if (this.socket === ws) { this.socket = null; this.failAll('Forge3D app disconnected') } })
      ws.on('error', () => {})
      ws.send(JSON.stringify({ type: 'welcome', server: 'forge3d-mcp-server' }))
    })
  }

  private onMessage(text: string) {
    let m: any; try { m = JSON.parse(text) } catch { return }
    if (m.type === 'hello') { this.info = { app: String(m.app ?? ''), version: String(m.version ?? '') }; return }
    const p = typeof m.id === 'string' ? this.pending.get(m.id) : undefined
    if (!p) return
    clearTimeout(p.timer); this.pending.delete(m.id)
    if (m.error) p.reject(new Error(String(m.error))); else p.resolve(m.result)
  }

  private failAll(reason: string) {
    for (const [id, p] of this.pending) { clearTimeout(p.timer); p.reject(new Error(reason)); this.pending.delete(id) }
  }

  call(tool: string, args: unknown): Promise<any> {
    const s = this.socket
    if (!s || s.readyState !== WebSocket.OPEN) return Promise.reject(new Error('The Forge3D app is not connected. Open the app, go to MCP > Bridge and tap Connect.'))
    const id = randomUUID()
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => { this.pending.delete(id); reject(new Error(`The app did not answer within ${this.timeoutMs / 1000}s`)) }, this.timeoutMs)
      this.pending.set(id, { resolve, reject, timer })
      s.send(JSON.stringify({ id, tool, args }), err => { if (err) { clearTimeout(timer); this.pending.delete(id); reject(err) } })
    })
  }

  close() { clearInterval(this.beat); this.failAll('server closing'); this.socket?.close(); this.wss.close() }
}
