import { loadConfig } from './config.js'
import { createApp } from './server.js'

const cfg = loadConfig()
const app = createApp(cfg, m => console.log(new Date().toISOString(), m))
app.server.listen(cfg.port, cfg.host, () => {
  console.log(`Forge3D MCP server on http://${cfg.host}:${cfg.port}`)
  console.log('  MCP endpoint : /mcp   (Authorization: Bearer <token>  or  X-API-Key)')
  console.log('  No-header URL: /t/<token>/mcp   or   /mcp?token=<token>')
  console.log('  App bridge   : ws(s)://<host>/bridge   (same token)')
})
for (const s of ['SIGINT', 'SIGTERM'] as const) process.on(s, () => app.close().then(() => process.exit(0)))
