import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';
import { tradingApi } from './auth/api.js';
import { Sell, Contact, Conversation, Inbox, Suggestions, SellerProfile, LocalEstimate } from './Trading.jsx';

vi.mock('./auth/AuthContext.jsx', () => ({ useAuth: () => ({ user: { id: 2 } }) }));
vi.mock('./auth/api.js', async original => ({
  ...await original(),
  tradingApi: { sell: vi.fn(), contact: vi.fn(), reply: vi.fn(), thread: vi.fn(), read: vi.fn(), inbox: vi.fn(),
    suggestions: vi.fn(), seller: vi.fn(), preview: vi.fn(), local: vi.fn() },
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
