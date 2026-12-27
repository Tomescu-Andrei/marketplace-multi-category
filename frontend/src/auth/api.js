export class ApiError extends Error {
  constructor(status, code, errors = []) {
    super(code);
    this.status = status;
    this.code = code;
    this.errors = errors;
  }
}

async function request(path, { signal, ...options } = {}) {
  const controller = new AbortController();
  const abort = () => controller.abort();
  signal?.addEventListener('abort', abort, { once: true });
  if (signal?.aborted) controller.abort();
  const timeout = setTimeout(abort, 15000);
  try {
    const response = await fetch(`/api/v1${path}`, {
      ...options, credentials: 'same-origin', cache: 'no-store', signal: controller.signal,
      headers: { Accept: 'application/json', ...options.headers },
    });
    if (response.status === 204) return null;
    const body = await response.json().catch(() => null);
    if (!response.ok) throw new ApiError(response.status, body?.code || 'HTTP_ERROR', body?.errors || []);
    if (body === null) throw new ApiError(502, 'INVALID_RESPONSE');
    return body;
  } catch (error) {
    if (signal?.aborted || error instanceof ApiError) throw error;
    throw new ApiError(0, 'NETWORK_ERROR');
  } finally {
    clearTimeout(timeout);
    signal?.removeEventListener('abort', abort);
  }
}

async function mutate(path, body, method = 'POST') {
  // Fetch a session-bound token for every mutation, including after login/logout rotations.
  const csrf = await request('/auth/csrf');
  const multipart = body instanceof FormData;
  return request(path, {
    method,
    headers: { ...(multipart ? {} : { 'Content-Type': 'application/json' }), [csrf.headerName]: csrf.token },
    ...(body === undefined ? {} : { body: multipart ? body : JSON.stringify(body) }),
  });
}

export const authApi = {
  async me(options) {
    try { return await request('/auth/me', options); }
    catch (error) { if (error.status === 401) return null; throw error; }
  },
  login: (values) => mutate('/auth/login', values),
  register: (values) => mutate('/auth/register', values),
  logout: () => mutate('/auth/logout'),
};

export const overviewApi = {
  ai: (options) => request('/admin/ai', options),
  home: (options) => request('/home', options),
  dashboard: (days, offset, options) => request('/dashboard?days=' + days + '&offset=' + offset, options),
};

export const listingsApi = {
  lookupBook: (isbn, options) => request(`/products/books/${encodeURIComponent(isbn)}`, options),
  estimatePcPart: (id) => mutate(`/valuations/pc-part/${encodeURIComponent(id)}`),
  previewPcPart: (values) => mutate('/valuations/pc-part/preview', values),
  lookupPcPart: (slug, query, options) =>
    request(`/products/pc-parts/${encodeURIComponent(slug)}?q=${encodeURIComponent(query)}`, options),
  estimateBook: (id) => mutate(`/valuations/book/${encodeURIComponent(id)}`),
  previewBook: (values) => mutate('/valuations/book/preview', values),
  estimateConsole: (id) => mutate(`/valuations/console/${encodeURIComponent(id)}`),
  previewConsole: (values) => mutate('/valuations/console/preview', values),
  estimateHandheld: (values) => mutate('/valuations/handheld', values),
  estimateLaptop: (values) => mutate('/valuations/laptop', values),
  list: (options, query = '') => request(`/listings${query}`, options),
  similar: (id, options) => request(`/listings/${encodeURIComponent(id)}/similar`, options),
  mine: (options, query) => request(`/listings/mine${query}`, options),
  find: (id, options) => request(`/listings/${encodeURIComponent(id)}`, options),
  categories: (options) => request('/categories', options),
  category: (id, options) => request(`/categories/${encodeURIComponent(id)}`, options),
  create(values, images) {
    if (!images?.length) return mutate('/listings', values);
    const body = new FormData();
    body.append('listing', new Blob([JSON.stringify(values)], { type: 'application/json' }));
    images.forEach((image) => body.append('images', image));
    return mutate('/listings/with-images', body);
  },
  update(id, values, photos) {
    const path = `/listings/${encodeURIComponent(id)}`;
    if (!photos) return mutate(path, values, 'PUT');
    const body = new FormData();
    body.append('listing', new Blob([JSON.stringify(values)], { type: 'application/json' }));
    body.append('imageOrder', new Blob([JSON.stringify(photos.map(({ position }) => position ?? null))], { type: 'application/json' }));
    photos.forEach(({ file }) => { if (file) body.append('images', file); });
    return mutate(`${path}/with-images`, body, 'PUT');
  },
  remove: (id) => mutate(`/listings/${encodeURIComponent(id)}`, undefined, 'DELETE'),
};

export const activityApi = {
  history: (query, options) => request(`/history${query}`, options),
  remember: (id) => mutate(`/history/${encodeURIComponent(id)}`, undefined, 'PUT'),
  forget: (id) => mutate(id == null ? '/history' : `/history/${encodeURIComponent(id)}`, undefined, 'DELETE'),
  favorites: (query, options) => request(`/favorites${query}`, options),
  favoriteIds: (ids, options) => request(`/favorites/ids?listingIds=${ids}`, options),
  setFavorite: (id, save) => mutate(`/favorites/${encodeURIComponent(id)}`, undefined, save ? 'PUT' : 'DELETE'),
  auctions: (query, options) => request(`/auctions/mine${query}`, options),
  notifications: (query, options) => request(`/notifications${query}`, options),
  unread: (options) => request('/notifications/unread-count', options),
  read: (id) => mutate(id == null ? '/notifications/read-all' : `/notifications/${encodeURIComponent(id)}/read`, undefined, 'PUT'),
};

export const tradingApi = {
  seller: (key, options) => request('/sellers/' + key, options),
  sell: (id, finalPrice) => mutate('/listings/' + id + '/sold', { finalPrice }),
  contact: (id, body) => mutate('/listings/' + id + '/messages', { body }),
  inbox: (offset, options) => request('/conversations?offset=' + offset, options),
  thread: (key, options) => request('/conversations/' + key, options),
  reply: (id, body) => mutate('/conversations/' + id, { body }),
  read: (id, through) => mutate('/conversations/' + id + '/read?through=' + through, undefined, 'PUT'),
  suggestions: (_, options) => request('/recommendations', options),
  local: (id) => mutate('/valuations/local/' + id),
  preview: (data) => mutate('/valuations/local/preview', data),
};

export const auctionApi = {
  limit: (id, options) => request('/listings/' + id + '/auction/limit', options),
  raise: (id, amount) => mutate('/listings/' + id + '/auction/limit', { amount }, 'PUT'),
  cancel: (id) => mutate(`/listings/${encodeURIComponent(id)}/auction/cancel`),
  get: (id, options) => request(`/listings/${encodeURIComponent(id)}/auction`, options),
  bids: (id, options) => request(`/listings/${encodeURIComponent(id)}/auction/bids`, options),
  create: (id, values) => mutate(`/listings/${encodeURIComponent(id)}/auction`, values),
  bid: (id, amount) => mutate(`/listings/${encodeURIComponent(id)}/auction/bids`, { amount }),
};

export function describeError(error) {
  if (error.code === 'AUCTION_CONFLICT') return 'Licitația s-a modificat sau oferta nu respectă pasul minim.';
  if (error.code === 'INVALID_AUCTION') return 'Verifică intervalul și condițiile licitației.';
  if (error.status === 409) return 'Username-ul sau adresa de e-mail este deja folosită. Alege alte date sau autentifică-te.';
  if (error.status === 401) return 'Datele de autentificare nu sunt corecte.';
  if (error.code === 'INVALID_CSRF_TOKEN') return 'Sesiunea formularului a expirat. Încearcă din nou.';
  if (error.status === 400) return 'Verifică informațiile introduse și încearcă din nou.';
  return 'Nu putem comunica momentan cu serverul. Verifică conexiunea și încearcă din nou.';
}
