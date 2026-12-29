import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, request } from '@/services/api/client'

const answers = (status: number, body: string) => vi.stubGlobal('fetch', vi.fn(async () => new Response(status === 204 ? null : body, { status })))

afterEach(() => vi.unstubAllGlobals())

describe('request', () => {
  it('gives the payload', async () => {
    answers(200, '{"status":{"message":"","metadata":{}},"payload":[1]}')
    expect(await request('/api/x')).toEqual([1])
  })

  it('tells why the server refuses', async () => {
    answers(409, '{"status":{"message":"There is already a flow named a","metadata":{}},"payload":null}')
    await expect(request('/api/x')).rejects.toMatchObject({ status: 409, message: 'There is already a flow named a' })
  })

  it('loads the page again when the session is over, for it to go and sign in', async () => {
    const reload = vi.fn()
    vi.stubGlobal('location', { reload })
    answers(499, '')
    await expect(request('/api/x')).rejects.toMatchObject({ status: 499 })
    expect(reload).toHaveBeenCalledOnce()
  })

  it('has something to tell when the server fails', async () => {
    answers(500, '<html>')
    await expect(request('/api/x')).rejects.toBeInstanceOf(ApiError)
  })
})
