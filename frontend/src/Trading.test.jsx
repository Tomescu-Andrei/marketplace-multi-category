import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';
import { tradingApi, auctionApi } from './auth/api.js';
import { Sell, Contact, Conversation, Inbox, Suggestions, SellerProfile, LocalEstimate } from './Trading.jsx';
import { AutoBid, PriceChart } from './listings/Bidding.jsx';

vi.mock('./auth/AuthContext.jsx', () => ({ useAuth: () => ({ user: { id: 2 } }) }));
vi.mock('./auth/api.js', async original => ({
  ...await original(),
  tradingApi: { sell: vi.fn(), contact: vi.fn(), reply: vi.fn(), thread: vi.fn(), read: vi.fn(), inbox: vi.fn(),
    suggestions: vi.fn(), seller: vi.fn(), preview: vi.fn(), local: vi.fn() },
  auctionApi: { limit: vi.fn(), raise: vi.fn() },
}));

const listing = { id: 3, title: 'Monitor IPS', currency: 'RON', price: 450, listingType: 'FIXED_PRICE' };
const conversation = { id: 8, listingId: 3, title: 'Monitor IPS', otherName: 'ana', preview: 'Bună', unread: 1,
  updatedAt: '2026-10-12T10:00:00Z' };
beforeEach(() => vi.resetAllMocks());

it('shows public offers and explains recommendations from favorites', async () => {
  tradingApi.seller.mockResolvedValue({ seller: { displayName: 'Ana', username: 'ana', createdAt: conversation.updatedAt, soldCount: 2 },
    listings: [listing] });
  const view = render(<MemoryRouter initialEntries={['/vanzatori/2']}><Routes>
    <Route path="/vanzatori/:id" element={<SellerProfile />} /></Routes></MemoryRouter>);
  expect(await screen.findByText(/2 produse vândute/)).toBeVisible();
  expect(screen.getByRole('link', { name: listing.title })).toHaveAttribute('href', '/anunturi/3');
  view.unmount();
  tradingApi.suggestions.mockResolvedValue([{ listing, basedOn: 'Ecran', favorite: true }]);
  render(<MemoryRouter><Suggestions /></MemoryRouter>);
  expect(await screen.findByText(/favoritul „Ecran”/)).toBeVisible();
});

it('asks for confirmation before submitting the realized price', async () => {
  const update = vi.fn();
  tradingApi.sell.mockResolvedValue(null);
  render(<Sell listing={listing} onDone={update} />);
  fireEvent.click(screen.getByText('Marchează ca vândut'));
  fireEvent.change(screen.getByLabelText('Preț final (RON)'), { target: { value: '409.50' } });
  expect(tradingApi.sell).not.toHaveBeenCalled();
  fireEvent.click(screen.getByText('Confirmă vânzarea'));
  await waitFor(() => expect(update).toHaveBeenCalledOnce());
  expect(tradingApi.sell).toHaveBeenCalledWith(3, 409.5);
});

it('opens a private thread, acknowledges received messages and replies', async () => {
  tradingApi.contact.mockResolvedValue({ conversationId: 8 });
  tradingApi.thread.mockResolvedValue({ conversation, messages: [
    { id: 7, senderId: 1, body: 'Mai este disponibil', sentAt: conversation.updatedAt },
    { id: 6, senderId: 2, body: 'Bună', sentAt: conversation.updatedAt },
  ] });
  tradingApi.read.mockResolvedValue(null);
  tradingApi.reply.mockResolvedValue({ id: 9 });
  render(<MemoryRouter><Routes><Route path="/" element={<Contact listingId={3} />} />
    <Route path="/mesaje/:id" element={<Conversation />} /></Routes></MemoryRouter>);
  fireEvent.click(screen.getByText('Scrie vânzătorului'));
  const compose = text => {
    fireEvent.change(screen.getByLabelText('Mesaj privat'), { target: { value: text } });
    fireEvent.click(screen.getByText('Trimite mesajul'));
  };
  compose('  Bună ');
  expect(await screen.findByText('Mai este disponibil')).toBeVisible();
  expect(tradingApi.contact).toHaveBeenCalledWith(3, 'Bună');
  expect(tradingApi.read).toHaveBeenCalledWith(8, 7);
  compose('Mulțumesc');
  await waitFor(() => expect(tradingApi.reply).toHaveBeenCalledWith('8', 'Mulțumesc'));
  await waitFor(() => expect(tradingApi.thread).toHaveBeenCalledTimes(2));
});

it('links unread messages to their conversation', async () => {
  tradingApi.inbox.mockResolvedValue([conversation]);
  render(<MemoryRouter><Inbox /></MemoryRouter>);
  expect(await screen.findByRole('link', { name: /1 necitit/ })).toHaveAttribute('href', '/mesaje/8');
});

it('shows insufficient local support and never silently fills an asking price', async () => {
  tradingApi.preview.mockResolvedValueOnce({ amount: null, sellerCount: 2 })
    .mockResolvedValueOnce({ amount: 389, currency: 'RON', sellerCount: 4 });
  render(<LocalEstimate preview={{ title: listing.title, listingType: 'FIXED_PRICE' }} />);
  fireEvent.click(screen.getByText('Calculează din date locale'));
  expect(await screen.findByText(/2 din minimum 3/)).toBeVisible();
  fireEvent.click(screen.getByText('Calculează din date locale'));
  expect(await screen.findByText(/389/)).toBeVisible();
  expect(screen.queryByText(/Date insuficiente/)).toBeNull();
});

it('distinguishes local offers, flags outliers and prevents stale or cross-currency adoption', async () => {
  const adopt = vi.fn();
  const preview = { draft: { currency: 'RON' }, listingType: 'FIXED_PRICE', title: 'Telefon' };
  const result = { amount: 1500, currency: 'RON', sellerCount: 3, basis: 'ASKING',
    matchingAttributes: ['Model', 'Marcă'], lowerQuartile: 1450, upperQuartile: 1550 };
  tradingApi.preview.mockResolvedValue(result);
  const view = render(<LocalEstimate preview={preview} askingPrice={2100} onUsePrice={adopt} />);
  fireEvent.click(screen.getByText('Calculează din date locale'));
  expect(await screen.findByText(/Prețuri cerute/)).toBeVisible();
  expect(screen.getByText(/40% peste/)).toBeVisible();
  expect(screen.getByText(/Model, Marcă/)).toBeVisible();
  expect(adopt).not.toHaveBeenCalled();
  fireEvent.click(screen.getByText('Folosește reperul local'));
  expect(adopt).toHaveBeenCalledWith('1500');
  view.rerender(<LocalEstimate preview={{ ...preview, draft: { currency: 'EUR' } }} onUsePrice={adopt} />);
  expect(screen.queryByText(/Prețuri cerute/)).toBeNull();
  fireEvent.click(screen.getByText('Calculează din date locale'));
  expect(await screen.findByText(/Prețuri cerute/)).toBeVisible();
  expect(screen.queryByText('Folosește reperul local')).toBeNull();
});

it('saves a private automatic bid ceiling and resynchronizes public state', async () => {
  const reload = vi.fn();
  auctionApi.limit.mockResolvedValue({ maximum: null });
  auctionApi.raise.mockResolvedValue({ maximum: 200 });
  render(<AutoBid auction={{ listingId: 3, startingPrice: 100, currentPrice: null, minimumIncrement: 5 }}
    user={{ id: 2 }} money={amount => amount + ' lei'} reload={reload} />);
  fireEvent.click(screen.getByText('Licitare automată'));
  await waitFor(() => expect(screen.getByText('Activează licitarea automată')).toBeEnabled());
  fireEvent.change(screen.getByLabelText('Limita ta maximă'), { target: { value: '200' } });
  fireEvent.click(screen.getByText('Activează licitarea automată'));
  expect(await screen.findByText('200 lei')).toBeVisible();
  expect(auctionApi.raise).toHaveBeenCalledWith(3, 200);
  expect(reload).toHaveBeenCalledOnce();
});

it('plots public prices chronologically and lets the user inspect each bid', () => {
  const bids = [{ id: 8, bidderId: 2, amount: 150, createdAt: '2026-10-12T11:00:00Z' },
    { id: 7, bidderId: 1, amount: 120, createdAt: '2026-10-12T10:30:00Z' }];
  render(<PriceChart auction={{ startingPrice: 100, startsAt: conversation.updatedAt }} bids={bids} money={value => value + ' lei'} />);
  expect(screen.getByText(/\+50%/)).toBeVisible();
  expect(screen.getByText('150 lei')).toBeVisible();
  fireEvent.change(screen.getByRole('slider'), { target: { value: '1' } });
  expect(screen.getByText('120 lei')).toBeVisible();
});
