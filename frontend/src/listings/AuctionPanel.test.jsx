import { act, fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { useAuth } from '../auth/AuthContext.jsx';
import { auctionApi, ApiError } from '../auth/api.js';
import AuctionPanel from './AuctionPanel.jsx';

vi.mock('../auth/AuthContext.jsx', () => ({ useAuth: vi.fn() }));

const listing = { id: 8, currency: 'RON' };
const scheduled = {
  listingId: 8, sellerId: 3, status: 'SCHEDULED', startingPrice: 100,
  startsAt: '2026-12-27T13:00:10Z', endsAt: '2026-12-27T13:01:00Z',
};
const open = { ...scheduled, status: 'OPEN' };

const sockets = [];
class FakeSocket {
  constructor(url) {
    this.url = url;
    sockets.push(this);
  }
  close = vi.fn();
  message(type, auction) { this.onmessage?.({ data: JSON.stringify({ type, auction }) }); }
}

beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(new Date('2026-12-27T13:00:00Z'));
  sockets.length = 0;
  vi.stubGlobal('WebSocket', FakeSocket);
  useAuth.mockReturnValue({ user: { id: 3 }, refresh: vi.fn() });
  vi.spyOn(auctionApi, 'get').mockResolvedValue(scheduled);
  vi.spyOn(auctionApi, 'bids').mockResolvedValue([]);
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

async function mount() {
  let view;
  await act(async () => { view = render(<MemoryRouter><AuctionPanel listing={listing} /></MemoryRouter>); });
  return view;
}
const tick = (ms) => act(async () => { await vi.advanceTimersByTimeAsync(ms); });

it('counts down to start and end from timestamps and stops when the server closes the auction', async () => {
  useAuth.mockReturnValue({ user: { id: 4 } });
  await mount();
  expect(screen.getByRole('timer')).toHaveTextContent('00:00:10');
  expect(screen.queryByText('Anulează licitația')).not.toBeInTheDocument();
  await tick(3000);
  expect(screen.getByRole('timer')).toHaveTextContent('00:00:07');
  expect(auctionApi.get).toHaveBeenCalledTimes(1);
  auctionApi.get.mockResolvedValue(open);
  await tick(7000);
  expect(screen.getByRole('timer')).toHaveTextContent('00:00:50');
  expect(screen.getByText('Licitează')).toBeEnabled();
  auctionApi.get.mockResolvedValue({ ...open, status: 'ENDED' });
  await tick(50000);
  expect(screen.getByText('Licitație: încheiată')).toBeVisible();
  expect(screen.queryByRole('timer')).not.toBeInTheDocument();
  expect(screen.queryByText('Licitează')).not.toBeInTheDocument();
  expect(sockets[0].close).toHaveBeenCalledOnce();
});

it('keeps days in long countdowns and hides seller actions from visitors', async () => {
  useAuth.mockReturnValue({ user: null });
  auctionApi.get.mockResolvedValue({ ...scheduled, startsAt: '2026-12-29T14:10:01Z' });
  await mount();
  expect(screen.getByRole('timer')).toHaveTextContent('2 zile 01:10:01');
  expect(screen.queryByText('Anulează licitația')).not.toBeInTheDocument();
});

it('cancels only after explicit confirmation and sends the current CSRF token', async () => {
  const fetch = vi.fn()
    .mockResolvedValueOnce({ status: 200, ok: true, json: async () => ({ headerName: 'X-CSRF-TOKEN', token: 'test' }) })
    .mockResolvedValueOnce({ status: 204, ok: true });
  vi.stubGlobal('fetch', fetch);
  await mount();
  fireEvent.click(screen.getByText('Anulează licitația'));
  fireEvent.click(screen.getByText('Renunță'));
  expect(fetch).not.toHaveBeenCalled();
  fireEvent.click(screen.getByText('Anulează licitația'));
  await act(async () => { fireEvent.click(screen.getByText('Confirmă anularea')); });
  expect(fetch.mock.calls[0][0]).toBe('/api/v1/auth/csrf');
  expect(fetch.mock.calls[1][0]).toBe('/api/v1/listings/8/auction/cancel');
  expect(fetch.mock.calls[1][1]).toMatchObject({ method: 'POST', headers: { 'X-CSRF-TOKEN': 'test' } });
  expect(screen.getByText('Licitație: anulată')).toBeVisible();
  expect(screen.queryByRole('timer')).not.toBeInTheDocument();
  expect(screen.queryByText('Anulează licitația')).not.toBeInTheDocument();
});

it('refreshes the auction after a cancellation conflicts with its start', async () => {
  vi.spyOn(auctionApi, 'cancel').mockRejectedValue(new ApiError(409, 'AUCTION_CONFLICT'));
  await mount();
  fireEvent.click(screen.getByText('Anulează licitația'));
  auctionApi.get.mockResolvedValue(open);
  await act(async () => { fireEvent.click(screen.getByText('Confirmă anularea')); });
  expect(screen.getByRole('alert')).toHaveTextContent('nu mai poate fi anulată');
  expect(screen.getByText('Licitație: activă')).toBeVisible();
  expect(screen.queryByText('Anulează licitația')).not.toBeInTheDocument();
  expect(screen.queryByText('Licitează')).not.toBeInTheDocument();
});

it('backs off after disconnections and restores missed history, ignoring older snapshots', async () => {
  await mount();
  expect(sockets[0].url).toMatch(/\/ws\/auctions\/8$/);
  act(() => { sockets[0].onopen(); sockets[0].onclose(); });
  await tick(999);
  expect(sockets).toHaveLength(1);
  await tick(1);
  act(() => sockets[1].onerror());
  await tick(1999);
  expect(sockets).toHaveLength(2);
  await tick(1);
  auctionApi.get.mockResolvedValue({ ...open, currentPrice: 125 });
  auctionApi.bids.mockResolvedValue([{ id: 5, amount: 125, bidderId: 4, createdAt: open.startsAt }]);
  await act(async () => { sockets[2].onopen(); });
  expect(screen.getByText('Licitație: activă')).toBeVisible();
  expect(screen.getByText(/cont 4/)).toBeVisible();
  act(() => sockets[2].message('snapshot', scheduled));
  expect(screen.getByText('Licitație: activă')).toBeVisible();
  expect(screen.getByText(/în timp real/)).toBeVisible();
});

it('clears pending reconnects when navigating away', async () => {
  const view = await mount();
  act(() => sockets[0].onclose());
  view.unmount();
  await tick(31000);
  expect(sockets).toHaveLength(1);
  expect(auctionApi.get).toHaveBeenCalledTimes(1);
});

it('refreshes missed transitions on return to a backgrounded tab', async () => {
  const hidden = vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
  await mount();
  fireEvent(document, new Event('visibilitychange'));
  expect(auctionApi.get).toHaveBeenCalledTimes(1);
  hidden.mockReturnValue(false);
  auctionApi.get.mockResolvedValue({ ...open, status: 'ENDED' });
  await act(async () => { fireEvent(document, new Event('visibilitychange')); });
  expect(screen.getByText('Licitație: încheiată')).toBeVisible();
  expect(screen.queryByRole('timer')).not.toBeInTheDocument();
});
