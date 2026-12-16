import { absoluteUrl, serverApi, type ServerRef } from './federation'

export interface DownloadLink {
  /** Fetches the file without any other credential; relative to the server that signed it. */
  url: string
  expiresAt: string
}

/** Asks the server holding a version for a link to its original file, absolute when that server is a paired one. */
export async function downloadLink(server: ServerRef | null, versionId: string): Promise<string> {
  const link = await serverApi<DownloadLink>(server, '/downloads', { method: 'POST', body: { versionId } })
  return absoluteUrl(server, link.url) ?? link.url
}

/** Lets the browser save the file of a link: the server sends it as an attachment, so the page stays open. */
export function startDownload(url: string, doc: Document = document) {
  const a = doc.createElement('a')
  a.href = url
  a.rel = 'noopener'
  a.style.display = 'none'
  doc.body.append(a)
  a.click()
  a.remove()
}
