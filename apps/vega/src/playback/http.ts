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
}

function get(url: string, type: 'text' | 'arraybuffer'): Promise<unknown> {
  return new Promise((resolve, reject) => {
    const request = new XMLHttpRequest();
    request.open('GET', url);
    request.responseType = type;
    request.timeout = TIMEOUT_MS;
    request.onload = () =>
      request.status === 200 ? resolve(request.response) : reject(new StreamError(request.status));
    request.onerror = () => reject(new StreamError(0));
    request.ontimeout = request.onerror;
    request.send();
  });
}

/** The address of a stream is its only credential: these requests carry no token. */
export const streamHttp: StreamHttp = {
  text: (url) => get(url, 'text') as Promise<string>,
  bytes: (url) => get(url, 'arraybuffer') as Promise<ArrayBuffer>,
};
