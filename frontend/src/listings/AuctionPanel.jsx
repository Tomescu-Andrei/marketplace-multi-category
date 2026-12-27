import { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import Field from '../components/Field.jsx';
import { useAuth } from '../auth/AuthContext.jsx';
import { auctionApi, describeError } from '../auth/api.js';
import './AuctionPanel.css';
import { AutoBid, PriceChart } from './Bidding.jsx';
import { Contact, LocalEstimate } from '../Trading.jsx';

const labels = { SCHEDULED: 'programată', OPEN: 'activă', ENDED: 'încheiată', CANCELLED: 'anulată' };
const finished = (auction) => auction?.status === 'ENDED' || auction?.status === 'CANCELLED';

// REST and socket snapshots can arrive out of order. Accepted bids strictly increase.
function newest(current, next) {
  if (!current) return next;
  if (finished(current) || (current.status === 'OPEN' && next.status === 'SCHEDULED')) return current;
  if (current.status === next.status && current.currentPrice > (next.currentPrice ?? 0)) return current;
  return next;
}

function useAuction(listingId) {
  const [auction, setAuction] = useState(null);
  const [bids, setBids] = useState(null);
  const [loadError, setLoadError] = useState('');
  const [connected, setConnected] = useState(false);
  const pending = useRef(null);
  const terminal = finished(auction);

  const reload = useCallback(async () => {
    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    const options = { signal: controller.signal };
    const [details, history] = await Promise.allSettled([
      auctionApi.get(listingId, options), auctionApi.bids(listingId, options),
    ]);
    if (controller.signal.aborted) return;
    if (details.status === 'fulfilled') setAuction((current) => newest(current, details.value));
    if (history.status === 'fulfilled') {
      setBids((previous) => previous?.length > history.value.length ? previous : history.value);
    }
    if (details.status === 'rejected') {
      setLoadError(details.reason.status === 404 ? 'Licitația nu este configurată.' : describeError(details.reason));
    } else {
      setLoadError(history.status === 'rejected' ? 'Nu am putut actualiza istoricul ofertelor.' : '');
    }
  }, [listingId]);

  useEffect(() => {
    reload();
    return () => pending.current?.abort();
  }, [reload]);

  useEffect(() => {
    if (terminal) return;
    const resume = () => { if (!document.hidden) reload(); };
    document.addEventListener('visibilitychange', resume);
    return () => document.removeEventListener('visibilitychange', resume);
  }, [terminal, reload]);

  useEffect(() => {
    if (terminal || typeof WebSocket === 'undefined') return;
    let socket;
    let retry;
    let attempts = 0;
    const scheme = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    const url = `${scheme}//${window.location.host}/ws/auctions/${encodeURIComponent(listingId)}`;

    function disconnect() {
      if (!socket) return;
      socket.onopen = socket.onmessage = socket.onclose = socket.onerror = null;
      socket.close();
      socket = null;
    }

    function reconnect() {
      disconnect();
      setConnected(false);
      retry = setTimeout(connect, Math.min(30000, 1000 * 2 ** attempts++));
    }

    function connect() {
      const reconnecting = attempts > 0;
      try {
        socket = new WebSocket(url);
      } catch {
        reconnect();
        return;
      }
      socket.onclose = socket.onerror = reconnect;
      socket.onopen = () => {
        setConnected(true);
        if (reconnecting) reload();
      };
      socket.onmessage = (message) => {
        let event;
        try { event = JSON.parse(message.data); } catch { return; }
        const update = event?.auction;
        if (update?.listingId !== listingId || !Object.hasOwn(labels, update.status)) return;
        attempts = 0;
        setAuction((current) => newest(current, update));
        // A snapshot can include offers placed during the initial connection handshake.
        if (event.type === 'bid' || event.type === 'status' || (!reconnecting && update.currentPrice != null)) reload();
      };
    }

    connect();
    return () => { clearTimeout(retry); disconnect(); };
  }, [listingId, terminal, reload]);

  return { auction, bids, loadError, connected, reload, setAuction };
}

function useCountdown(deadline, reload) {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    if (!Number.isFinite(deadline)) return;
    let timer;
    let stopped = false;
    async function tick() {
      const current = Date.now();
      setNow(current);
      const remaining = deadline - current;
      if (remaining <= 0) await reload();
      if (!stopped) timer = setTimeout(tick, remaining > 0 ? remaining % 1000 || 1000 : 1000);
    }
    tick();
    return () => { stopped = true; clearTimeout(timer); };
  }, [deadline, reload]);
  return Math.max(0, Math.ceil((deadline - now) / 1000));
}

function clock(seconds) {
  const days = Math.floor(seconds / 86400);
  const time = [Math.floor(seconds / 3600) % 24, Math.floor(seconds / 60) % 60, seconds % 60]
    .map((value) => String(value).padStart(2, '0')).join(':');
  return days ? `${days} ${days === 1 ? 'zi' : 'zile'} ${time}` : time;
}

export default function AuctionPanel({ listing }) {
  const { user, refresh } = useAuth();
  const { auction, bids, loadError, connected, reload, setAuction } = useAuction(listing.id);
  const [amount, setAmount] = useState('');
  const [failure, setFailure] = useState('');
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const status = auction?.status;
  const scheduled = status === 'SCHEDULED';
  const deadline = Date.parse(scheduled ? auction.startsAt : status === 'OPEN' ? auction.endsAt : null);
  const seconds = useCountdown(deadline, reload);

  async function changeAuction(cancel) {
    if (busy) return;
    setBusy(true);
    setFailure('');
    try {
      if (cancel) {
        await auctionApi.cancel(listing.id);
        setAuction((current) => ({ ...current, status: 'CANCELLED' }));
      } else {
        await auctionApi.bid(listing.id, Number(amount));
        setAmount('');
      }
      await reload();
    } catch (error) {
      if (error.status === 401) {
        setFailure('Autentifică-te din nou pentru a continua.');
        await refresh({ background: true });
      } else if (error.status === 409) {
        setFailure(cancel ? 'Licitația a început și nu mai poate fi anulată.' : 'Oferta nu a fost acceptată. Verifică prețul actual.');
        await reload();
      } else setFailure(describeError(error));
    } finally { setBusy(false); setConfirming(false); }
  }

  const warning = loadError && <p className="notice error" role="alert">{loadError}
    <button className="market-link" type="button" onClick={reload}>Încearcă din nou</button>
  </p>;
  if (!auction) return warning || <p role="status">Se încarcă licitația.</p>;
  const seller = user?.id === auction.sellerId;
  const canBid = status === 'OPEN' && user && !seller && seconds > 0;
  const money = (value) => new Intl.NumberFormat('ro-RO', { style: 'currency', currency: listing.currency }).format(value);
  return <section className="market-panel auction-panel" aria-label="Licitația">
    <h2>Licitație: {labels[status]}</h2>
    {!finished(auction) && <div className="auction-clock">
      <span>{scheduled ? 'Începe în' : 'Timp rămas'}</span>
      <strong role="timer">{seconds > 0 ? clock(seconds) : 'Se verifică starea…'}</strong>
    </div>}
    {warning}
    {!finished(auction) && <p className="auction-live-status">O ofertă în ultimele 30 de secunde adaugă 60 de secunde.
      {' '}Prelungiri {auction.extensions ?? 0}/10.</p>}
    {auction.extensions > 0 && <p role="status">Licitația a fost prelungită cu {auction.extensions * 60} de secunde în total.</p>}
    <dl className="account-details">
      <div><dt>Oferta de pornire</dt><dd>{money(auction.startingPrice)}</dd></div>
      <div><dt>Oferta curentă</dt><dd>{auction.currentPrice == null ? 'Nicio ofertă' : money(auction.currentPrice)}</dd></div>
      {status === 'SCHEDULED' && <div><dt>Începe la</dt><dd>{new Date(auction.startsAt).toLocaleString('ro-RO')}</dd></div>}
      <div><dt>Se încheie</dt><dd>{new Date(auction.endsAt).toLocaleString('ro-RO')}</dd></div>
      {auction.winnerId && <div><dt>Câștigător (ID cont)</dt><dd>{auction.winnerId}</dd></div>}
    </dl>
    {!seller && (!finished(auction) || (user && auction.winnerId === user.id)) && <Contact listingId={listing.id} />}
    {canBid && <AutoBid key={user.id} auction={auction} user={user} money={money} reload={reload} />}
    {canBid && auction.highestBidderId != null && <p role="status">{user.id === auction.highestBidderId
      ? 'Conduci licitația.' : 'Un alt participant conduce licitația.'}</p>}
    {seller && scheduled && seconds > 0 && (confirming
      ? <div className="delete-confirm">
        <p>Confirmi anularea licitației? Anunțul va fi închis definitiv.</p>
        <div className="listing-actions">
          <button type="button" className="danger-button" disabled={busy} onClick={() => changeAuction(true)}>
            {busy ? 'Se anulează…' : 'Confirmă anularea'}
          </button>
          <button type="button" className="market-link" disabled={busy} onClick={() => setConfirming(false)}>Renunță</button>
        </div>
      </div>
      : <button className="danger-button" type="button" onClick={() => setConfirming(true)}>Anulează licitația</button>)}
    {canBid && <form className="auction-bid-form" onSubmit={(event) => {
      event.preventDefault();
      changeAuction(false);
    }}>
      <Field label={`Oferta ta (${listing.currency})`} type="number" min="0.01" max="999999999999.99" step="0.01"
        value={amount} onChange={(event) => setAmount(event.target.value)} required />
      <button className="primary-button" type="submit" disabled={busy}>{busy ? 'Se trimite oferta…' : 'Licitează'}</button>
    </form>}
    {auction.status === 'OPEN' && !user && <p><Link className="market-link" to="/login">Autentifică-te</Link> pentru a licita.</p>}
    {auction.status === 'OPEN' && user?.id === auction.sellerId && <p>Poți urmări ofertele aici. Vânzătorul nu poate licita la propriul anunț.</p>}
    {failure && <p className="notice error" role="alert">{failure}</p>}
    {user && !finished(auction) && <LocalEstimate key={auction.currentPrice} listing={{ ...listing, listingType: 'AUCTION' }} />}
    {bids?.length > 0 && <PriceChart auction={auction} bids={bids} money={money} />}
    <h3>Istoric oferte</h3>
    {bids && (bids.length ? <ol className="auction-bids">{bids.map((bid) => <li key={bid.id}>
      {money(bid.amount)} — cont {bid.bidderId}, {new Date(bid.createdAt).toLocaleString('ro-RO')}
    </li>)}</ol> : <p>Nu au fost plasate oferte.</p>)}
    {!finished(auction) && <p className="auction-live-status" role="status">{connected
      ? 'Ofertele și starea se actualizează în timp real.'
      : typeof WebSocket === 'undefined' ? 'Actualizările live nu sunt disponibile.' : 'Se conectează la licitație…'}</p>}
  </section>;
}
