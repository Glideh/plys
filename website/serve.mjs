// Local preview: rebuilds the site on every page request and serves dist/ (default port 5180).
//   node serve.mjs [port]
import { createServer } from 'node:http'
import { readFile } from 'node:fs/promises'
import { extname, join, normalize } from 'node:path'
import { build } from './build.mjs'

const port = Number(process.argv[2] || process.env.PORT || 5180)
const types = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.webp': 'image/webp',
  '.ico': 'image/x-icon',
  '.xml': 'application/xml',
  '.txt': 'text/plain; charset=utf-8',
}

let { outDir } = await build()

createServer(async (req, res) => {
  let path = normalize(decodeURIComponent(new URL(req.url, 'http://localhost').pathname)).replace(/^(\.\.[/\\])+/, '')
  if (path.endsWith('/')) path += 'index.html'
  try {
    if (path.endsWith('.html')) ({ outDir } = await build())
    const body = await readFile(join(outDir, path))
    res.writeHead(200, { 'content-type': types[extname(path)] || 'application/octet-stream' })
    res.end(body)
  } catch (err) {
    if (err.code !== 'ENOENT' && err.code !== 'EISDIR') console.error(err)
    res.writeHead(404, { 'content-type': types['.html'] })
    res.end(await readFile(join(outDir, '404.html')).catch(() => 'Not found'))
  }
}).listen(port, () => console.log(`plys.app preview on http://localhost:${port}`))
