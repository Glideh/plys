const TIMEOUT_MS = 60_000;

/** A file of the stream could not be loaded. `status` is 0 when the server did not answer. */
export class StreamError extends Error {
  constructor(readonly status: number) {
    super(`stream ${status}`);
    this.name = 'StreamError';
  }
}

export interface StreamHttp {
  text(url: string): Promise<string>;
  bytes(url: string): Promise<ArrayBuffer>;
  /** Null while the server has nothing to give yet. */
  subtitles(url: string): Promise<{text: string; complete: boolean} | null>;
}

function get(url: string, type: 'text' | 'arraybuffer', accepted = [200]): Promise<XMLHttpRequest> {
  return new Promise((resolve, reject) => {
    const request = new XMLHttpRequest();
    request.open('GET', url);
    request.responseType = type;
    request.timeout = TIMEOUT_MS;
    request.onload = () =>
      accepted.includes(request.status) ? resolve(request) : reject(new StreamError(request.status));
    request.onerror = () => reject(new StreamError(0));
    request.ontimeout = request.onerror;
    request.send();
  });
}

/** The address of a stream is its only credential: these requests carry no token. */
export const streamHttp: StreamHttp = {
  text: async (url) => (await get(url, 'text')).response,
  bytes: async (url) => (await get(url, 'arraybuffer')).response,
  subtitles: async (url) => {
    const request = await get(url, 'text', [200, 202]);
    const complete = request.getResponseHeader('X-Subtitles-Complete') !== 'false';
    return request.status === 202 ? null : {text: request.response, complete};
  },
};
