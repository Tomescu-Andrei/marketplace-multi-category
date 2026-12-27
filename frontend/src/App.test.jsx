import { act, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import App from './App.jsx';
import { AuthProvider } from './auth/AuthContext.jsx';
import { ApiError, auctionApi, authApi, listingsApi } from './auth/api.js';

vi.mock('./auth/api.js', async (original) => ({
  ...await original(),
  authApi: { me: vi.fn(), login: vi.fn(), register: vi.fn(), logout: vi.fn() },
  auctionApi: { get: vi.fn(), bids: vi.fn(), bid: vi.fn() },
  listingsApi: { list: vi.fn(), mine: vi.fn(), find: vi.fn(), categories: vi.fn(), category: vi.fn(),
    create: vi.fn(), update: vi.fn(), remove: vi.fn() },
}));
const account = { id: 2, username: 'ana.demo', email: 'seller@example.test', displayName: 'Ana', createdAt: '2026-11-01T10:00:00Z' };
const mount = (path = '/login') => render(<MemoryRouter initialEntries={[path]}><AuthProvider><App /></AuthProvider></MemoryRouter>);

beforeEach(() => { vi.resetAllMocks(); authApi.me.mockResolvedValue(null); authApi.logout.mockResolvedValue(null); });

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
  const books = { id: 2, name: 'Books', attributes: [
    { code: 'author', name: 'Author', dataType: 'TEXT', required: true },
  ] };
  const listing = { id: 5, categoryId: 1, title: 'Laptop', description: 'În stare bună', listingType: 'FIXED_PRICE',
    price: 1250.5, currency: 'RON', attributes: { brand: 'Lenovo', year: 2022, packaging: false } };

  beforeEach(() => {
    listingsApi.categories.mockResolvedValue([electronics, books]);
    listingsApi.category.mockImplementation(async (id) => Number(id) === 1 ? electronics : books);
    listingsApi.create.mockResolvedValue(listing);
    listingsApi.find.mockResolvedValue(listing);
    listingsApi.list.mockResolvedValue([listing]);
  });

  it('opens a listing from the public catalog as a visitor', async () => {
    const user = userEvent.setup();
    mount('/');
    await user.click(await screen.findByRole('link', { name: 'Laptop' }));
    expect(await screen.findByRole('heading', { name: 'Laptop' })).toBeVisible();
    expect(await screen.findByText('Original packaging')).toBeVisible();
    expect(screen.getByText('Nu')).toBeVisible();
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

  it('returns to publishing after login and sends only the selected category attributes with their types', async () => {
    authApi.login.mockResolvedValue(account);
    const user = userEvent.setup();
    mount('/anunturi/nou');
    await user.type(await screen.findByLabelText('Username sau e-mail'), account.username);
    await user.type(screen.getByLabelText('Parolă'), 'Test-password-2026!');
    await user.click(screen.getByRole('button', { name: 'Intră în cont' }));

    const category = await screen.findByLabelText('Categorie');
    await user.selectOptions(category, '2');
    await user.type(await screen.findByLabelText('Author'), 'Valoare veche');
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
