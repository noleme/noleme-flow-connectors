export interface ApiResponse<T> {
  status: { message: string; metadata: Record<string, unknown> }
  payload: T
}

export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
    /** The `status.metadata` of the response, empty when it has none. */
    readonly metadata: Record<string, unknown> = {},
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE'
  body?: unknown
  signal?: AbortSignal
}

/** Without those that are empty. */
export const queryOf = (all: Record<string, string | number>) => String(new URLSearchParams(Object.entries(all).filter(([, value]) => value !== '').map(([key, value]) => [key, String(value)])))

export async function request<T>(url: string, options: RequestOptions = {}): Promise<T> {
  const response = await send(url, options)
  if (response.status === 204)
    return undefined as T
  return ((await response.json()) as ApiResponse<T>).payload
}

/** For an answer that is made of lines of JSON: gives each of them when it comes. */
export async function* requestLines<T>(url: string, options: RequestOptions = {}): AsyncGenerator<T> {
  const parts = (await send(url, options)).body!.pipeThrough(new TextDecoderStream()).getReader()
  let rest = ''
  for (let part = await parts.read(); !part.done; part = await parts.read()) {
    const lines = (rest + part.value).split('\n')
    rest = lines.pop()!
    yield* lines.filter(line => line).map(line => JSON.parse(line) as T)
  }
  if (rest)
    yield JSON.parse(rest) as T
}

async function send(url: string, options: RequestOptions): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json, application/x-ndjson', 'X-Requested-With': 'JavaScript' }
  if (options.body !== undefined)
    headers['Content-Type'] = 'application/json'

  const body = options.body === undefined ? undefined : JSON.stringify(options.body)
  const response = await fetch(url, { method: options.method ?? 'GET', headers, body, signal: options.signal }).catch(() => {
    throw new ApiError(0, 'The server doesn’t answer.')
  })
  /* The session is over. The page can go to sign in again, and a request of its script can't */
  if (response.status === 499)
    window.location.reload()
  if (!response.ok)
    throw await apiError(response)
  return response
}

/** The server explains what it refuses. It doesn't explain its own failures. */
async function apiError(response: Response): Promise<ApiError> {
  try {
    const { status } = (await response.json()) as ApiResponse<unknown>
    if (status.message)
      return new ApiError(response.status, status.message, status.metadata)
  }
  catch {
    // Not one of its answers
  }
  return new ApiError(response.status, `Unexpected error (${response.status}), see the server’s log.`)
}

export function errorText(error: unknown): string {
  return error instanceof Error ? error.message : String(error)
}
