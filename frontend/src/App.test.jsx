import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import App from './App.jsx';
import { AuthProvider } from './auth/AuthContext.jsx';
import { ApiError, activityApi, auctionApi, authApi, listingsApi, overviewApi, tradingApi } from './auth/api.js';

vi.mock('./auth/api.js', async (original) => ({
  ...await original(),
  overviewApi: { home: vi.fn(), dashboard: vi.fn(), ai: vi.fn() },
  tradingApi: { suggestions: vi.fn() },
  authApi: { me: vi.fn(), login: vi.fn(), register: vi.fn(), logout: vi.fn() },
  auctionApi: { get: vi.fn(), bids: vi.fn(), bid: vi.fn() },
  activityApi: { unread: vi.fn(), notifications: vi.fn(), read: vi.fn(), auctions: vi.fn(),
    history: vi.fn(), remember: vi.fn(), forget: vi.fn(),
    favorites: vi.fn(), favoriteIds: vi.fn(), setFavorite: vi.fn() },
  listingsApi: { list: vi.fn(), mine: vi.fn(), find: vi.fn(), categories: vi.fn(), category: vi.fn(),
    similar: vi.fn(),
    create: vi.fn(), update: vi.fn(), remove: vi.fn(), estimatePcPart: vi.fn(), lookupBook: vi.fn() },
}));
const account = { id: 2, username: 'ana.demo', email: 'seller@example.test', displayName: 'Ana', createdAt: '2026-11-01T10:00:00Z' };
const mount = (path = '/login') => render(<MemoryRouter initialEntries={[path]}><AuthProvider><App /></AuthProvider></MemoryRouter>);

beforeEach(() => {
  vi.resetAllMocks();
  authApi.me.mockResolvedValue(null);
  authApi.logout.mockResolvedValue(null);
  activityApi.unread.mockResolvedValue(0);
  listingsApi.similar.mockResolvedValue([]);
  activityApi.remember.mockResolvedValue(null);
  activityApi.favoriteIds.mockResolvedValue([]);
});

describe('AI evaluation', () => {
  it('does not request private results for a regular account', async () => {
    authApi.me.mockResolvedValue(account);
    mount('/admin/ai');
    expect(await screen.findByText('Salut, Ana.')).toBeVisible();
    expect(overviewApi.ai).not.toHaveBeenCalled();
  });
  it('separates local outcomes by currency and external models by scale', async () => {
    authApi.me.mockResolvedValue({ ...account, aiAdmin: true });
    const segment = { category: 'Laptopuri', type: 'FIXED_PRICE', currency: 'RON', version: 'local-knn-v2',
      listings: 4, estimates: 2, sold: 1, predicted: 1, mae: 50, rmse: 50, r2: null, p95Micros: 10 };
    overviewApi.ai.mockResolvedValue({
      segments: [segment, { ...segment, currency: 'EUR', predicted: 0 }],
      recent: [{ ...segment, prediction: 1600, actual: 1550, soldAt: '2026-11-30T10:00:00Z' }],
      experiments: [{ slug: 'ram', algorithm: 'XGBoost', active: true, unit: 'USD', version: 'ram-v1',
        rows: 80, mae: 39, medianMae: 100, rmse: 90, r2: 0.9, importance: { modules: 11 } },
      { slug: 'handheld', algorithm: 'Random Forest', active: true, unit: 'NORMALIZED', version: 'v1',
        rows: 100, mae: .2, medianMae: .5, rmse: .3, r2: .85 }],
    });
    mount('/admin/ai');
    expect(await screen.findByText('50%')).toBeVisible();
    expect(screen.getByText('Număr module')).toBeVisible();
    expect(screen.getByRole('img', { name: /Estimări și rezultate/ })).toBeVisible();
    fireEvent.change(screen.getByLabelText('Monedă'), { target: { value: 'EUR' } });
    expect(screen.queryByRole('img', { name: /Estimări și rezultate/ })).toBeNull();
    fireEvent.change(screen.getByLabelText('Categorie experimentală'), { target: { value: 'handheld' } });
    expect(screen.getByText(/scor normalizat/)).toBeVisible();
    expect(screen.queryByText('Număr module')).toBeNull();
  });
});

describe('authentication screens', () => {
  it('focuses the first invalid field in visual order', async () => {
    const user = userEvent.setup(); mount('/register');
    await user.click(await screen.findByRole('button', { name: 'Creează contul' }));
    expect(screen.getByLabelText('Nume afișat')).toHaveFocus();
    expect(authApi.register).not.toHaveBeenCalled();
  });
  it('allows revealing and hiding a password without clearing it', async () => {
    const user = userEvent.setup(); mount();
    const password = await screen.findByLabelText('Parolă');
    await user.type(password, 'Test-password-2026!');
    await user.click(screen.getByRole('button', { name: 'Arată parola' }));
    expect(password).toHaveAttribute('type', 'text');
    await user.click(screen.getByRole('button', { name: 'Ascunde parola' }));
    expect(password).toHaveAttribute('type', 'password');
    expect(password).toHaveValue('Test-password-2026!');
  });
  it('redirects an anonymous visitor away from the account page', async () => {
    mount('/cont');
    expect(await screen.findByRole('heading', { name: 'Bine ai revenit.' })).toBeVisible();
  });
  it('registers without sending confirmation, then pre-fills the login username', async () => {
    authApi.register.mockResolvedValue(account);
    const user = userEvent.setup(); mount('/register');
    await user.type(await screen.findByLabelText('Nume afișat'), 'Ana');
    await user.type(screen.getByLabelText('Username', { exact: true }), account.username);
    await user.type(screen.getByLabelText('Adresă de e-mail'), account.email);
    await user.type(screen.getByLabelText('Parolă', { exact: true }), 'Test-password-2026!');
    await user.type(screen.getByLabelText('Confirmă parola'), 'Test-password-2026!');
    await user.click(screen.getByRole('button', { name: 'Creează contul' }));
    expect(await screen.findByRole('status')).toHaveTextContent('Contul tău este pregătit');
    expect(screen.getByLabelText('Username sau e-mail')).toHaveValue(account.username);
    expect(screen.getByLabelText('Parolă', { exact: true })).toHaveValue('');
    expect(authApi.register).toHaveBeenCalledWith({ displayName: 'Ana', username: account.username, email: account.email, password: 'Test-password-2026!' });
  });
  it('keeps mismatched passwords out of the API and focuses the invalid field', async () => {
    const user = userEvent.setup(); mount('/register');
    await user.type(await screen.findByLabelText('Nume afișat'), 'Ana');
    await user.type(screen.getByLabelText('Username', { exact: true }), account.username);
    await user.type(screen.getByLabelText('Adresă de e-mail'), account.email);
    await user.type(screen.getByLabelText('Parolă', { exact: true }), 'Test-password-2026!');
    await user.type(screen.getByLabelText('Confirmă parola'), 'Different-password!');
    await user.click(screen.getByRole('button', { name: 'Creează contul' }));
    expect(screen.getByText('Parolele nu coincid.')).toBeVisible();
    expect(screen.getByLabelText('Confirmă parola')).toHaveFocus();
    expect(authApi.register).not.toHaveBeenCalled();
  });
  it('logs in, shows the account and logs out', async () => {
    authApi.login.mockResolvedValue(account);
    const user = userEvent.setup(); mount();
    await user.type(await screen.findByLabelText('Username sau e-mail'), account.username);
    await user.type(screen.getByLabelText('Parolă'), 'Test-password-2026!');
    await user.click(screen.getByRole('button', { name: 'Intră în cont' }));
    expect(await screen.findByRole('heading', { name: 'Salut, Ana.' })).toBeVisible();
    expect(authApi.login).toHaveBeenCalledWith({ identifier: account.username, password: 'Test-password-2026!' });
    expect(screen.getByText(account.email)).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Deconectare' }));
    expect(await screen.findByRole('heading', { name: 'Bine ai revenit.' })).toBeVisible();
    expect(screen.getByRole('status')).toHaveTextContent('Te-ai deconectat');
    expect(authApi.logout).toHaveBeenCalledTimes(1);
  });
  it('restores an existing session when loading a protected URL', async () => {
    authApi.me.mockResolvedValue(account); mount('/cont');
    expect(await screen.findByRole('heading', { name: 'Salut, Ana.' })).toBeVisible();
    expect(screen.queryByLabelText('Parolă')).not.toBeInTheDocument();
  });
  it('shows a useful login error without navigating to the account page', async () => {
    authApi.login.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    const user = userEvent.setup(); mount();
    await user.type(await screen.findByLabelText('Username sau e-mail'), account.email);
    await user.type(screen.getByLabelText('Parolă'), 'Wrong-password!');
    await user.click(screen.getByRole('button', { name: 'Intră în cont' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Datele de autentificare nu sunt corecte.');
    expect(screen.getByRole('button', { name: 'Intră în cont' })).toBeEnabled();
  });
  it('supports retry after an initial backend outage', async () => {
    authApi.me.mockRejectedValueOnce(new ApiError(0, 'NETWORK_ERROR')).mockResolvedValueOnce(null);
    const user = userEvent.setup(); mount();
    expect(await screen.findByRole('alert')).toHaveTextContent('Nu putem comunica');
    await user.click(screen.getByRole('button', { name: 'Încearcă din nou' }));
    expect(await screen.findByLabelText('Username sau e-mail')).toBeVisible();
  });
  it('does not restore an old session from a delayed refresh after logout', async () => {
    let resolveRefresh;
    const pendingRefresh = new Promise((resolve) => { resolveRefresh = resolve; });
    authApi.me.mockResolvedValue(account);
    const user = userEvent.setup();
    await act(async () => { mount('/cont'); });
    expect(screen.getByRole('heading', { name: 'Salut, Ana.' })).toBeVisible();
    authApi.me.mockReturnValue(pendingRefresh);
    fireEvent.focus(window);
    expect(authApi.me).toHaveBeenCalledTimes(2);
    await user.click(screen.getByRole('button', { name: 'Deconectare' }));
    await screen.findByRole('heading', { name: 'Bine ai revenit.' });
    await act(async () => resolveRefresh(account));
    expect(screen.queryByRole('heading', { name: 'Salut, Ana.' })).not.toBeInTheDocument();
  });
});

describe('listing screens', () => {
  const electronics = { id: 1, name: 'Electronics', attributes: [
    { code: 'brand', name: 'Brand', dataType: 'TEXT', required: true },
    { code: 'year', name: 'Year', dataType: 'NUMBER', required: false },
    { code: 'packaging', name: 'Original packaging', dataType: 'BOOLEAN', required: false },
  ] };
  const books = { id: 2, name: 'Books', slug: 'books', attributes: [
    { code: 'author', name: 'Autor', dataType: 'TEXT', required: true },
    { code: 'isbn', name: 'ISBN', dataType: 'TEXT' },
    { code: 'publisher', name: 'Editură', dataType: 'TEXT' },
    { code: 'publication_year', name: 'Anul publicării', dataType: 'NUMBER' },
    { code: 'language', name: 'Limba', dataType: 'TEXT' },
    { code: 'page_count', name: 'Număr de pagini', dataType: 'NUMBER' },
  ] };
  const listing = { id: 5, categoryId: 1, title: 'Laptop', description: 'În stare bună', listingType: 'FIXED_PRICE',
    price: 1250.5, currency: 'RON', attributes: { brand: 'Lenovo', year: 2022, packaging: false } };

  beforeEach(() => {
    listingsApi.categories.mockResolvedValue([electronics, books]);
    overviewApi.home.mockResolvedValue({ categories: [{ ...electronics, slug: 'electronics', active: 1 }, { ...books, slug: 'books', active: 0 }],
      auctions: [], latest: [listing] });
    tradingApi.suggestions.mockResolvedValue([]);
    listingsApi.category.mockImplementation(async (id) => Number(id) === 1 ? electronics : books);
    listingsApi.create.mockResolvedValue(listing);
    listingsApi.find.mockResolvedValue(listing);
    listingsApi.list.mockResolvedValue([listing]);
  });

  it('saves from the catalog and removes from the private favorites page', async () => {
    authApi.me.mockResolvedValue(account);
    activityApi.setFavorite.mockResolvedValue(null);
    activityApi.favorites.mockResolvedValueOnce([listing]).mockResolvedValue([]);
    mount('/anunturi');
    fireEvent.click(await screen.findByRole('button', { name: /Adaugă la favorite/ }));
    expect(await screen.findByRole('button', { name: /Elimină din favorite/ })).toHaveAttribute('aria-pressed', 'true');
    expect(activityApi.setFavorite).toHaveBeenCalledWith(listing.id, true);
    fireEvent.click(screen.getByRole('link', { name: 'Favorite' }));
    expect(await screen.findByRole('heading', { name: 'Favorite' })).toBeVisible();
    fireEvent.click(await screen.findByRole('button', { name: /Elimină din favorite/ }));
    expect(await screen.findByText(/Nu ai salvat încă/)).toBeVisible();
    expect(activityApi.setFavorite).toHaveBeenLastCalledWith(listing.id, false);
  });

  it('shows a saved favorite on detail and preserves it when removal fails', async () => {
    authApi.me.mockResolvedValue(account);
    activityApi.favoriteIds.mockResolvedValue([listing.id]);
    activityApi.setFavorite.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    mount('/anunturi/5');
    fireEvent.click(await screen.findByRole('button', { name: /Elimină din favorite/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Nu am putut actualiza favoritele');
    expect(screen.getByRole('button', { name: /Elimină din favorite/ })).toHaveAttribute('aria-pressed', 'true');
  });

  it('shows a bidder’s position and filters auctions by seller', async () => {
    authApi.me.mockResolvedValue(account);
    const auction = { listingId: 5, title: 'Laptop', sellerId: 8, currency: 'RON', myBid: 100, currentPrice: 120,
      bidCount: 2, endsAt: '2027-01-03T10:00:00Z', status: 'OPEN' };
    activityApi.auctions.mockResolvedValueOnce([auction])
      .mockResolvedValue([{ ...auction, sellerId: account.id, status: 'ENDED', winnerId: 7, myBid: null }]);
    mount('/licitatii');
    expect(await screen.findByText('Ai fost supralicitat')).toBeVisible();
    expect(screen.getByRole('link', { name: 'Laptop' })).toHaveAttribute('href', '/anunturi/5');
    expect(screen.getByText('Oferta ta maximă')).toHaveTextContent('100');
    auctionApi.bids.mockResolvedValue([
      { id: 2, bidderId: 7, amount: 120, createdAt: auction.endsAt },
      { id: 1, bidderId: account.id, amount: 100, createdAt: auction.endsAt },
    ]);
    fireEvent.click(screen.getByRole('button', { name: 'Vezi ofertele mele' }));
    expect(await screen.findByText(/100,00.*RON ·/)).toBeVisible();
    expect(screen.queryByText(/120,00.*RON ·/)).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Publicate de mine' }));
    expect(await screen.findByText('Vândut')).toBeVisible();
    expect(activityApi.auctions).toHaveBeenLastCalledWith('?role=SELLER&limit=21&offset=0', expect.anything());
  });

  it('marks individual notifications and the entire inbox read and refreshes the badge', async () => {
    authApi.me.mockResolvedValue(account);
    const item = { id: 8, listingId: 5, type: 'WON', title: 'Laptop', currency: 'RON', amount: 150,
      createdAt: '2026-12-01T10:00:00Z', readAt: null };
    const other = { ...item, id: 7, type: 'OUTBID' };
    const read = { ...item, readAt: item.createdAt };
    activityApi.unread.mockResolvedValueOnce(2).mockResolvedValueOnce(1).mockResolvedValue(0);
    activityApi.notifications.mockResolvedValueOnce([item, other]).mockResolvedValueOnce([read, other])
      .mockResolvedValue([read, { ...other, readAt: item.createdAt }]);
    activityApi.read.mockResolvedValue(null);
    mount('/notificari');
    expect(await screen.findByText('Ai câștigat licitația')).toBeVisible();
    expect(await screen.findByLabelText('2 necitite')).toBeVisible();
    fireEvent.click(screen.getAllByRole('button', { name: 'Marchează ca citită' })[0]);
    expect(await screen.findByLabelText('1 necitită')).toBeVisible();
    expect(activityApi.read).toHaveBeenCalledWith(8);
    fireEvent.click(screen.getByRole('button', { name: 'Marchează toate ca citite' }));
    await act(async () => {});
    expect(activityApi.read).toHaveBeenLastCalledWith(undefined);
    expect(screen.queryByRole('button', { name: 'Marchează ca citită' })).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/necitit/)).not.toBeInTheDocument();
  });

  it.each(['/favorite', '/licitatii', '/notificari', '/istoric', '/dashboard'])('requires login for %s', async (path) => {
    mount(path);
    expect(await screen.findByLabelText('Username sau e-mail')).toBeVisible();
    expect(activityApi.unread).not.toHaveBeenCalled();
    expect(activityApi.favorites).not.toHaveBeenCalled();
    expect(activityApi.history).not.toHaveBeenCalled();
    expect(overviewApi.dashboard).not.toHaveBeenCalled();
    expect(activityApi.auctions).not.toHaveBeenCalled();
    expect(activityApi.notifications).not.toHaveBeenCalled();
  });

  it('searches the catalog directly from the homepage without sending private requests', async () => {
    mount('/');
    fireEvent.change(await screen.findByLabelText('Caută în Piața'), { target: { value: ' Lenovo & Acer ' } });
    fireEvent.click(screen.getByRole('button', { name: 'Caută' }));
    expect(await screen.findByLabelText('Caută după titlu')).toHaveValue('Lenovo & Acer');
    expect(new URLSearchParams(listingsApi.list.mock.calls.at(-1)[1]).get('q')).toBe('Lenovo & Acer');
    expect(tradingApi.suggestions).not.toHaveBeenCalled();
  });

  it('opens the selected category and resets the initial filter', async () => {
    mount('/');
    fireEvent.click(await screen.findByRole('link', { name: /Electronice/ }));
    expect(await screen.findByLabelText('Marcă')).toBeVisible();
    expect(screen.getByLabelText('Categorie')).toHaveValue('1');
    expect(listingsApi.list.mock.calls.at(-1)[1]).toContain('categoryId=1');
    fireEvent.click(screen.getByRole('button', { name: 'Resetează filtrele' }));
    await waitFor(() => expect(listingsApi.list.mock.calls.at(-1)[1]).not.toContain('categoryId'));
  });

  it('shows recommended items and current auction prices to a signed-in visitor', async () => {
    authApi.me.mockResolvedValue(account);
    tradingApi.suggestions.mockResolvedValue([{ listing, basedOn: 'Ultrabook' }]);
    overviewApi.home.mockResolvedValue({ categories: [], auctions: [{ listing: {
      ...listing, id: 8, listingType: 'AUCTION', price: null, title: 'Monitor', auctionStartingPrice: 100 },
      endsAt: new Date(Date.now() + 600000).toISOString(), currentPrice: 420, bids: 7 }], latest: [listing] });
    mount('/');
    expect(await screen.findByText(/Similar cu „Ultrabook”/)).toBeVisible();
    expect(screen.getAllByRole('link', { name: 'Laptop' })).toHaveLength(1);
    expect(screen.getByText('7 oferte')).toBeVisible();
    expect(screen.getByText(/420/)).toHaveTextContent('420 RON');
    expect(screen.getByRole('link', { name: 'Panoul meu' })).toHaveAttribute('href', '/dashboard');
  });

  it('changes dashboard windows, inspects daily sales and pages through seller listings', async () => {
    authApi.me.mockResolvedValue(account);
    overviewApi.dashboard.mockImplementation(async (days, offset) => ({
      personal: { favorites: 5, unreadMessages: 2, participating: 1 }, active: 6, saved: 18,
      days: Array.from({ length: days }, (_, i) => ({ date: new Date(2026, 1, i + 1).toISOString().slice(0, 10),
        views: 1, sales: i === 1 ? 2 : 0 })),
      revenue: [{ currency: 'RON', total: 345, sales: 2 }],
      listings: [{ ...listing, title: offset ? 'Tastatură' : 'Laptop', status: 'ACTIVE', views: days, favorites: 1, conversations: 1 }],
      hasMore: !offset,
    }));
    mount('/dashboard');
    expect(await screen.findByText(/345/)).toHaveTextContent('345 RON');
    fireEvent.click(screen.getByRole('button', { name: '7 zile' }));
    expect(await screen.findByRole('slider')).toHaveAttribute('max', '6');
    fireEvent.click(screen.getByRole('button', { name: 'Vânzări' }));
    expect(screen.getByRole('slider')).toHaveValue('1');
    fireEvent.click(screen.getByRole('button', { name: 'Înainte' }));
    expect(await screen.findByText('Tastatură')).toBeVisible();
    expect(overviewApi.dashboard).toHaveBeenLastCalledWith(7, 8, expect.anything());
  });

  it('opens a listing from the public catalog as a visitor', async () => {
    const user = userEvent.setup();
    mount('/');
    await user.click(await screen.findByRole('link', { name: 'Laptop' }));
    expect(await screen.findByRole('heading', { name: 'Laptop' })).toBeVisible();
    expect(await screen.findByText('Original packaging')).toBeVisible();
    expect(screen.getByText('Nu')).toBeVisible();
  });

  const parts = ['graphics-cards', 'monitors', 'ram', 'processors', 'motherboards', 'ssds'];
  it.each(parts)('separates catalog and local prices for %s', async (slug) => {
    authApi.me.mockResolvedValue(account);
    listingsApi.category.mockResolvedValue({ ...electronics, slug, attributes: [
      { code: 'part_condition', name: 'Stare', dataType: 'TEXT', required: true },
    ] });
    listingsApi.estimatePcPart.mockResolvedValueOnce({
      catalogUsd: 421.15, localMedian: 1150, currency: 'RON', comparableCount: 4,
    }).mockResolvedValueOnce({ catalogUsd: null, localMedian: null, currency: 'RON', comparableCount: 2 });
    const user = userEvent.setup();
    mount('/anunturi/5');
    await user.click(await screen.findByText('Estimare AI și prețuri locale'));
    const calculate = screen.getByRole('button', { name: 'Calculează estimarea' });
    await user.click(calculate);
    expect(listingsApi.estimatePcPart).toHaveBeenCalledWith(5);
    expect(await screen.findByText(/421,15 USD/)).toBeVisible();
    expect(screen.getByText(/1\.150,00 RON/)).toBeVisible();
    await user.click(calculate);
    expect(await screen.findByText(/2 din minimum 3/)).toBeVisible();
    expect(screen.getByText(/nu acoperă această configurație/)).toBeVisible();
    expect(screen.queryByText(/421,15 USD/)).not.toBeInTheDocument();
  });

  it.each([
    ['processors', 'base_clock_ghz', '4.2', 'microarchitecture', 'ZEN 4'],
    ['motherboards', 'memory_slots', '4', 'chipset', 'B550'],
    ['ssds', 'capacity_gb', '2000', 'drive_format', 'M.2-2280'],
  ])('publishes %s with a model name and numeric specifications', async (slug, numeric, value, code, label) => {
    authApi.me.mockResolvedValue(account);
    const category = { id: 7, name: slug, slug, suggestions: { [code]: [label] },
      attributes: ['part_model', numeric, code].map(key => ({
        code: key, name: key, required: true, dataType: key === numeric ? 'NUMBER' : 'TEXT',
      })) };
    listingsApi.categories.mockResolvedValue([category]);
    listingsApi.category.mockResolvedValue(category);
    const user = userEvent.setup();
    mount('/anunturi/nou');
    await user.selectOptions(await screen.findByLabelText('Categorie'), '7');
    const model = await screen.findByLabelText('part_model');
    expect(model).toBeRequired();
    expect(screen.getByLabelText(code).list.options[0].value).toBe(label);
    fireEvent.change(model, { target: { value: 'Model X' } });
    fireEvent.change(screen.getByLabelText(code), { target: { value: label } });
    fireEvent.change(screen.getByLabelText(numeric), { target: { value } });
    fireEvent.change(screen.getByLabelText('Titlu'), { target: { value: 'Model X' } });
    fireEvent.change(screen.getByLabelText('Descriere'), { target: { value: 'În stare bună' } });
    fireEvent.change(screen.getByLabelText('Preț (RON)'), { target: { value: '800' } });
    await user.click(screen.getByRole('button', { name: 'Publică anunțul' }));
    expect(listingsApi.create).toHaveBeenCalledWith(expect.objectContaining({
      attributes: { part_model: 'Model X', [code]: label, [numeric]: Number(value) },
    }));
  });

  it('suggests supported GPU configurations and requires the component condition', async () => {
    authApi.me.mockResolvedValue(account);
    const gpu = { id: 4, name: 'Plăci video', slug: 'graphics-cards',
      attributes: [
        { code: 'gpu_model', name: 'Model GPU', dataType: 'TEXT', required: true },
        { code: 'part_condition', name: 'Stare', dataType: 'TEXT', required: true },
      ], suggestions: { gpu_model: ['RX 9060 XT 16 GB'] } };
    listingsApi.categories.mockResolvedValue([gpu]);
    listingsApi.category.mockResolvedValue(gpu);
    const user = userEvent.setup();
    mount('/anunturi/nou');
    await user.selectOptions(await screen.findByLabelText('Categorie'), '4');
    const input = await screen.findByLabelText('Model GPU');
    expect(input.list.options[0].value).toBe('RX 9060 XT 16 GB');
    expect(screen.getByLabelText('Stare')).toBeRequired();
    await user.selectOptions(screen.getByLabelText('Stare'), 'Bună');
    expect(screen.getByLabelText('Stare')).toHaveValue('Bună');
  });

  it('updates a scheduled auction at its start and end without WebSocket events', async () => {
    vi.useFakeTimers();
    vi.stubGlobal('WebSocket', undefined);
    try {
      vi.setSystemTime(new Date('2026-12-08T14:00:00Z'));
      authApi.me.mockResolvedValue(account);
      listingsApi.find.mockResolvedValue({ ...listing, listingType: 'AUCTION', price: null });
      const scheduled = { listingId: listing.id, sellerId: 10, status: 'SCHEDULED',
        startsAt: '2026-12-08T14:00:10Z', endsAt: '2026-12-08T14:01:00Z', startingPrice: 1 };
      auctionApi.bids.mockResolvedValue([]);
      auctionApi.get.mockResolvedValueOnce(scheduled)
        .mockRejectedValueOnce(new ApiError(0, 'NETWORK_ERROR'))
        .mockResolvedValueOnce({ ...scheduled, status: 'OPEN' })
        .mockResolvedValueOnce({ ...scheduled, status: 'ENDED' });

      await act(async () => { mount(`/anunturi/${listing.id}`); });
      expect(screen.getByText('Începe la')).toBeVisible();
      expect(screen.queryByRole('button', { name: 'Licitează' })).not.toBeInTheDocument();

      await act(async () => { await vi.advanceTimersByTimeAsync(10_000); });
      expect(screen.getByRole('heading', { name: 'Licitație: programată' })).toBeVisible();
      await act(async () => { await vi.advanceTimersByTimeAsync(1000); });
      expect(screen.getByRole('button', { name: 'Licitează' })).toBeVisible();

      await act(async () => { await vi.advanceTimersByTimeAsync(49_000); });
      expect(screen.getByRole('heading', { name: 'Licitație: încheiată' })).toBeVisible();
      expect(screen.queryByRole('button', { name: 'Licitează' })).not.toBeInTheDocument();
    } finally {
      vi.useRealTimers();
      vi.unstubAllGlobals();
    }
  });

  it('combines text, boolean and numeric filters and resets them on category changes', async () => {
    mount('/anunturi');
    await screen.findByRole('option', { name: 'Electronics' });
    const category = screen.getByLabelText('Categorie');
    fireEvent.change(category, { target: { value: '1' } });
    fireEvent.change(await screen.findByLabelText('Marcă'), { target: { value: 'Lenovo' } });
    fireEvent.change(screen.getByLabelText('An minim'), { target: { value: '2021' } });
    fireEvent.change(screen.getByLabelText('An maxim'), { target: { value: '2019' } });
    fireEvent.change(screen.getByLabelText('Original packaging'), { target: { value: 'false' } });
    fireEvent.click(screen.getByRole('button', { name: 'Caută' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('valoarea minimă');
    fireEvent.change(screen.getByLabelText('An maxim'), { target: { value: '2024' } });
    fireEvent.click(screen.getByRole('button', { name: 'Caută' }));
    expect(await screen.findByRole('link', { name: 'Laptop' })).toBeVisible();
    expect(Object.fromEntries(new URLSearchParams(listingsApi.list.mock.calls.at(-1)[1]))).toMatchObject({
      'spec.brand': 'Lenovo', 'spec.packaging': 'false', 'minSpec.year': '2021', 'maxSpec.year': '2024',
    });
    fireEvent.change(category, { target: { value: '2' } });
    expect(await screen.findByLabelText('Autor')).toBeVisible();
    expect(screen.queryByLabelText('Marcă')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Resetează filtrele' }));
    expect(screen.queryByLabelText('Autor')).not.toBeInTheDocument();
  });

  it('shows recommendations publicly without tracking anonymous views', async () => {
    listingsApi.similar.mockResolvedValue([{ listing: { ...listing, id: 8, title: 'ThinkPad' }, matchingAttributes: ['brand'] }]);
    mount('/anunturi/5');
    expect(await screen.findByRole('link', { name: 'ThinkPad' })).toHaveAttribute('href', '/anunturi/8');
    expect(screen.getByText('În comun · Lenovo')).toBeVisible();
    expect(activityApi.remember).not.toHaveBeenCalled();
  });

  it('records only the viewed listing and allows individual removal and confirmed clearing', async () => {
    authApi.me.mockResolvedValue(account);
    const earlier = { ...listing, id: 7, title: 'Monitor' };
    activityApi.history.mockResolvedValueOnce([listing, earlier]).mockResolvedValueOnce([earlier]).mockResolvedValue([]);
    activityApi.forget.mockResolvedValue(null);
    mount('/anunturi/5');
    expect(await screen.findByRole('heading', { name: 'Laptop' })).toBeVisible();
    expect(activityApi.remember).toHaveBeenCalledWith(5);
    fireEvent.click(screen.getByText('Mai multe'));
    fireEvent.click(screen.getByRole('link', { name: 'Istoric' }));
    fireEvent.click((await screen.findAllByRole('button', { name: 'Elimină din istoric' }))[0]);
    await waitFor(() => expect(screen.queryByRole('link', { name: 'Laptop' })).not.toBeInTheDocument());
    expect(await screen.findByRole('link', { name: 'Monitor' })).toHaveAttribute('href', '/anunturi/7');
    expect(activityApi.forget).toHaveBeenCalledWith(5);
    fireEvent.click(screen.getByRole('button', { name: 'Șterge istoricul' }));
    expect(activityApi.forget).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: 'Confirmă ștergerea' }));
    expect(await screen.findByText(/Istoricul este gol/)).toBeVisible();
    expect(activityApi.forget).toHaveBeenLastCalledWith(undefined);
  });

  it('combines catalog filters in the same request', async () => {
    const user = userEvent.setup();
    mount('/anunturi');
    await user.type(await screen.findByLabelText('Caută după titlu'), 'laptop');
    await screen.findByRole('option', { name: 'Electronics' });
    await user.selectOptions(screen.getByLabelText('Categorie'), '1');
    await user.type(screen.getByLabelText('Preț minim (RON)'), '100');
    await user.selectOptions(screen.getByLabelText('Sortează după'), 'PRICE_ASC');
    await user.click(screen.getByRole('button', { name: 'Caută' }));
    const [, query] = listingsApi.list.mock.calls.at(-1);
    expect(Object.fromEntries(new URLSearchParams(query))).toEqual({
      q: 'laptop', categoryId: '1', minPrice: '100', sort: 'PRICE_ASC', limit: '21', offset: '0',
    });
  });

  it('uses the cover first and switches the large photo from the thumbnails', async () => {
    listingsApi.find.mockResolvedValue({ ...listing, imageUrls: ['/cover.png', '/back.png'] });
    const user = userEvent.setup();
    mount('/anunturi/5');
    expect(await screen.findByRole('button', { name: 'Mărește poza 1' })).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Arată poza 2' }));
    expect(screen.getByRole('button', { name: 'Mărește poza 2' })).toBeVisible();
    expect(screen.getByRole('button', { name: 'Arată poza 2' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('asks for confirmation before removing an owned listing', async () => {
    authApi.me.mockResolvedValue(account);
    listingsApi.mine.mockResolvedValueOnce([listing]).mockResolvedValueOnce([]);
    listingsApi.remove.mockResolvedValue(null);
    const user = userEvent.setup();
    mount('/anunturi/ale-mele');
    await user.click(await screen.findByRole('button', { name: 'Șterge' }));
    expect(listingsApi.remove).not.toHaveBeenCalled();
    await user.click(screen.getByRole('button', { name: 'Confirmă ștergerea' }));
    expect(await screen.findByText('Nu sunt anunțuri de afișat aici.')).toBeVisible();
    expect(listingsApi.remove).toHaveBeenCalledWith(listing.id);
  });

  const book = { isbn: '9789735050597', title: 'Solenoid', author: 'Mircea Cărtărescu',
    publisher: 'Humanitas', publicationYear: 2015, language: 'Română', pageCount: 840 };

  async function startBook() {
    authApi.me.mockResolvedValue(account);
    mount('/anunturi/nou');
    fireEvent.change(await screen.findByLabelText('Categorie'), { target: { value: '2' } });
    fireEvent.change(await screen.findByLabelText('ISBN'), { target: { value: '978-973-50-5059-7' } });
    return screen.getByRole('button', { name: 'Caută cartea' });
  }

  it('fills only empty fields and publishes editable metadata as typed attributes', async () => {
    listingsApi.lookupBook.mockResolvedValue(book);
    listingsApi.find.mockResolvedValue({ ...listing, title: 'Solenoid cu autograf', categoryId: 2,
      attributes: { author: book.author, isbn: book.isbn } });
    const lookup = await startBook();
    fireEvent.change(screen.getByLabelText('Titlu'), { target: { value: 'Solenoid cu autograf' } });
    fireEvent.click(lookup);
    expect(await screen.findByDisplayValue('Mircea Cărtărescu')).toBeVisible();
    expect(listingsApi.lookupBook).toHaveBeenCalledWith(book.isbn, expect.anything());
    expect(screen.getByLabelText('Titlu')).toHaveValue('Solenoid cu autograf');
    fireEvent.change(screen.getByLabelText('Număr de pagini'), { target: { value: '842' } });
    fireEvent.change(screen.getByLabelText('Descriere'), { target: { value: 'Stare bună' } });
    fireEvent.change(screen.getByLabelText('Preț (RON)'), { target: { value: '40' } });
    fireEvent.click(screen.getByRole('button', { name: 'Publică anunțul' }));
    expect(await screen.findByRole('heading', { name: 'Solenoid cu autograf' })).toBeVisible();
    expect(listingsApi.create).toHaveBeenCalledWith(expect.objectContaining({
      title: 'Solenoid cu autograf', attributes: {
        isbn: '978-973-50-5059-7', author: book.author, publisher: 'Humanitas',
        publication_year: 2015, language: 'Română', page_count: 842,
      },
    }));
  });

  it('fills the title on Enter and discards suggestions on category change', async () => {
    listingsApi.lookupBook.mockResolvedValue(book);
    await startBook();
    fireEvent.keyDown(screen.getByLabelText('ISBN'), { key: 'Enter' });
    expect(await screen.findByDisplayValue('Solenoid')).toBeVisible();
    expect(listingsApi.create).not.toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText('Categorie'), { target: { value: '1' } });
    expect(await screen.findByLabelText('Brand')).toBeVisible();
    expect(screen.queryByLabelText('ISBN')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Titlu')).toHaveValue('');
  });

  it('keeps the form usable during an outage and rejects malformed codes locally', async () => {
    listingsApi.lookupBook.mockRejectedValue(new ApiError(503, 'BOOK_LOOKUP_UNAVAILABLE'));
    const lookup = await startBook();
    fireEvent.click(lookup);
    expect(await screen.findByText(/Căutarea nu este disponibilă/)).toBeVisible();
    fireEvent.change(screen.getByLabelText('ISBN'), { target: { value: '123' } });
    fireEvent.click(lookup);
    expect(screen.getByText(/Verifică ISBN-ul/)).toBeVisible();
    expect(listingsApi.lookupBook).toHaveBeenCalledTimes(1);
    expect(screen.getByLabelText('Autor')).toBeEnabled();
  });

  it('keeps saved book fields and removes only suggestions when the ISBN changes', async () => {
    authApi.me.mockResolvedValue(account);
    listingsApi.find.mockResolvedValue({ ...listing, sellerId: account.id, categoryId: 2, title: 'Titlu salvat',
      attributes: { isbn: book.isbn, author: 'Autor salvat' } });
    listingsApi.lookupBook.mockResolvedValue(book);
    mount('/anunturi/5/editeaza');
    fireEvent.click(await screen.findByRole('button', { name: 'Caută cartea' }));
    expect(await screen.findByDisplayValue('Humanitas')).toBeVisible();
    expect(screen.getByLabelText('Titlu')).toHaveValue('Titlu salvat');
    expect(screen.getByLabelText('Autor')).toHaveValue('Autor salvat');
    fireEvent.change(screen.getByLabelText('Limba'), { target: { value: 'Engleză' } });
    fireEvent.change(screen.getByLabelText('ISBN'), { target: { value: '' } });
    expect(screen.getByLabelText('Limba')).toHaveValue('Engleză');
    expect(screen.getByLabelText('Editură')).toHaveValue('');
  });

  it('ignores a late response and allows manual completion when a book is missing', async () => {
    let finish;
    listingsApi.lookupBook.mockReturnValueOnce(new Promise((resolve) => { finish = resolve; }))
      .mockRejectedValueOnce(new ApiError(404, 'NOT_FOUND'));
    const lookup = await startBook();
    fireEvent.click(lookup);
    fireEvent.change(screen.getByLabelText('ISBN'), { target: { value: '9789735091958' } });
    await act(async () => finish(book));
    expect(screen.getByLabelText('Titlu')).toHaveValue('');
    fireEvent.click(lookup);
    expect(await screen.findByText(/Ediția nu a fost găsită/)).toBeVisible();
    fireEvent.change(screen.getByLabelText('Autor'), { target: { value: book.author } });
    expect(screen.getByLabelText('Autor')).toHaveValue(book.author);
  });

  it('returns to publishing after login and sends only the selected category attributes with their types', async () => {
    authApi.login.mockResolvedValue(account);
    const user = userEvent.setup();
    mount('/anunturi/nou');
    await user.type(await screen.findByLabelText('Username sau e-mail'), account.username);
    await user.type(screen.getByLabelText('Parolă'), 'Test-password-2026!');
    await user.click(screen.getByRole('button', { name: 'Intră în cont' }));

    const category = await screen.findByLabelText('Categorie');
    await user.selectOptions(category, '2');
    await user.type(await screen.findByLabelText('Autor'), 'Valoare veche');
    await user.selectOptions(category, '1');
    await user.type(await screen.findByLabelText('Brand'), 'Lenovo');
    await user.type(screen.getByLabelText('Year'), '2022');
    await user.selectOptions(screen.getByLabelText('Original packaging'), 'false');
    await user.type(screen.getByLabelText('Titlu'), 'Laptop');
    await user.type(screen.getByLabelText('Descriere'), 'În stare bună');
    await user.type(screen.getByLabelText('Preț (RON)'), '1250.50');
    await user.click(screen.getByRole('button', { name: 'Publică anunțul' }));

    expect(await screen.findByRole('heading', { name: 'Laptop' })).toBeVisible();
    expect(listingsApi.create).toHaveBeenCalledWith({
      categoryId: 1, title: 'Laptop', description: 'În stare bună', listingType: 'FIXED_PRICE',
      price: 1250.5, currency: 'RON', attributes: { brand: 'Lenovo', year: 2022, packaging: false },
    });
  });
});
