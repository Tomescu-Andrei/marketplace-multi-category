import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, activityApi, authApi, listingsApi } from './api.js';

const response = (status, body) => ({ status, ok: status >= 200 && status < 300, json: async () => body });
afterEach(() => vi.unstubAllGlobals());

it('sends listing JSON and photos in cover order with a fresh CSRF token', async () => {
  const fetch = vi.fn()
    .mockResolvedValueOnce(response(200, { headerName: 'X-CSRF-TOKEN', token: 'upload-token' }))
    .mockResolvedValueOnce(response(201, { id: 12 }));
  vi.stubGlobal('fetch', fetch);
  const cover = new File(['cover'], 'cover.png', { type: 'image/png' });
  const second = new File(['second'], 'second.jpg', { type: 'image/jpeg' });
  await expect(listingsApi.create({ title: 'Lampă' }, [cover, second])).resolves.toEqual({ id: 12 });
  const [path, options] = fetch.mock.calls[1];
  expect(path).toBe('/api/v1/listings/with-images');
  expect(options.headers).toEqual({ Accept: 'application/json', 'X-CSRF-TOKEN': 'upload-token' });
  expect(options.body.get('listing').type).toBe('application/json');
  expect(options.body.getAll('images')).toEqual([cover, second]);
});

it('looks up books with a same-origin GET and no mutation token', async () => {
  const fetch = vi.fn().mockResolvedValue(response(200, { title: 'Solenoid' }));
  vi.stubGlobal('fetch', fetch);
  await expect(listingsApi.lookupBook('9789735050597')).resolves.toEqual({ title: 'Solenoid' });
  expect(fetch).toHaveBeenCalledTimes(1);
  expect(fetch).toHaveBeenCalledWith('/api/v1/products/books/9789735050597',
    expect.objectContaining({ credentials: 'same-origin' }));
});

it('sends authenticated activity changes with fresh CSRF tokens', async () => {
  const fetch = vi.fn(async (path) => path.endsWith('/csrf')
    ? response(200, { headerName: 'X-CSRF-TOKEN', token: 'activity' }) : response(204));
  vi.stubGlobal('fetch', fetch);
  await activityApi.setFavorite(8, true);
  await activityApi.setFavorite(8, false);
  await activityApi.read(7);
  await activityApi.read();
  expect(fetch.mock.calls.filter(([path]) => !path.endsWith('/csrf'))
    .map(([path, options]) => [path, options.method, options.headers['X-CSRF-TOKEN']])).toEqual([
    ['/api/v1/favorites/8', 'PUT', 'activity'], ['/api/v1/favorites/8', 'DELETE', 'activity'],
    ['/api/v1/notifications/7/read', 'PUT', 'activity'], ['/api/v1/notifications/read-all', 'PUT', 'activity'],
  ]);
});

describe('session API', () => {
  it('renews the CSRF token for login and for the next logout mutation', async () => {
    const fetch = vi.fn()
      .mockResolvedValueOnce(response(200, { headerName: 'X-CSRF-TOKEN', token: 'anonymous-token' }))
      .mockResolvedValueOnce(response(200, { id: 2, email: 'seller@example.test' }))
      .mockResolvedValueOnce(response(200, { headerName: 'X-CSRF-TOKEN', token: 'authenticated-token' }))
      .mockResolvedValueOnce(response(204));
    vi.stubGlobal('fetch', fetch);
    await authApi.login({ email: 'seller@example.test', password: 'Test-password-2026!' });
    await authApi.logout();
    expect(fetch.mock.calls.map(([path]) => path)).toEqual(['/api/v1/auth/csrf', '/api/v1/auth/login', '/api/v1/auth/csrf', '/api/v1/auth/logout']);
    expect(fetch.mock.calls[1][1]).toMatchObject({ credentials: 'same-origin', headers: { 'X-CSRF-TOKEN': 'anonymous-token' } });
    expect(fetch.mock.calls[3][1]).toMatchObject({ headers: { 'X-CSRF-TOKEN': 'authenticated-token' } });
  });
  it('treats a missing session as anonymous but surfaces server failures', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(response(401, { code: 'UNAUTHENTICATED' })).mockResolvedValueOnce(response(503, { code: 'HTTP_ERROR' })));
    await expect(authApi.me()).resolves.toBeNull();
    await expect(authApi.me()).rejects.toMatchObject({ status: 503 });
  });
  it('preserves structured server validation errors', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(response(200, { headerName: 'X-CSRF-TOKEN', token: 'token' })).mockResolvedValueOnce(response(400, { code: 'VALIDATION_FAILED', errors: [{ field: 'email', message: 'Invalid email' }] })));
    await expect(authApi.register({})).rejects.toMatchObject({ status: 400, errors: [{ field: 'email', message: 'Invalid email' }] });
  });
  it('reports an unreachable backend without pretending the session is logged out', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')));
    await expect(authApi.me()).rejects.toMatchObject({ code: 'NETWORK_ERROR' });
  });
  it('rejects successful HTML responses from a broken proxy', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ status: 200, ok: true, json: async () => { throw new SyntaxError(); } }));
    await expect(authApi.me()).rejects.toBeInstanceOf(ApiError);
  });
});
