import { useState } from 'react';
import { auctionApi, describeError } from '../auth/api.js';

export function AutoBid({ auction, user, money, reload }) {
  const [maximum, setMaximum] = useState(null);
  const [busy, setBusy] = useState(false);
  const [ready, setReady] = useState(false);
  const [error, setError] = useState('');
  const [amount, setAmount] = useState('');
  const leading = user.id === auction.highestBidderId;

  async function load() {
    if (busy) return;
    setBusy(true);
    setError('');
    try {
      const result = await auctionApi.limit(auction.listingId);
      setMaximum(result.maximum);
      setReady(true);
    } catch (failure) { setError(describeError(failure)); }
    finally { setBusy(false); }
  }

  async function submit(event) {
    event.preventDefault();
    if (busy) return;
    setBusy(true);
    setError('');
    try {
      const result = await auctionApi.raise(auction.listingId, Number(amount));
      setMaximum(result.maximum);
      setAmount('');
      await reload();
    } catch (failure) {
      setError(failure.status === 409 ? 'Verifică oferta minimă și limita salvată. Limita poate doar crește.' : describeError(failure));
      if (failure.status === 409) await reload();
    } finally { setBusy(false); }
  }

  const minimum = auction.currentPrice == null ? auction.startingPrice
    : Math.round((auction.currentPrice + auction.minimumIncrement) * 100) / 100;
  return <details className="trade-action" onToggle={event => { if (event.currentTarget.open) load(); }}>
    <summary>Licitare automată</summary>
    <p>Licitezi cu pasul minim până la limita ta privată, inclusiv când ești offline. La egalitate are prioritate
      prima limită. După confirmare o poți doar mări. Rezerva se verifică la închidere pe baza ofertei publice.</p>
    {maximum != null && <p role="status">Limita ta este <strong>{money(maximum)}</strong>.
      {!leading && auction.currentPrice >= maximum && ' Ai fost supralicitat.'}</p>}
    {error && <p role="alert">{error} <button type="button" className="market-link" onClick={load}>Reîncarcă limita</button></p>}
    <form className="trade-form" onSubmit={submit}>
      <label>Limita ta maximă<input required type="number" step="0.01" min={Math.max(minimum, maximum == null ? 0 : (Math.round(maximum * 100) + 1) / 100)}
        max="999999999999.99" value={amount} onChange={event => setAmount(event.target.value)} /></label>
      <button className="primary-button" disabled={busy || !ready}>{maximum == null ? 'Activează licitarea automată' : 'Mărește limita'}</button>
    </form>
  </details>;
}

export function PriceChart({ auction, bids, money }) {
  const [selection, setSelection] = useState(null);
  const points = [{ amount: auction.startingPrice, createdAt: auction.startsAt },
    ...[...bids].sort((a, b) => a.id - b.id)];
  const last = points.at(-1);
  const duration = Math.max(1, Date.parse(last.createdAt) - Date.parse(auction.startsAt));
  const diff = last.amount - auction.startingPrice;
  const x = point => 12 + 496 * Math.min(1, Math.max(0, Date.parse(point.createdAt) - Date.parse(auction.startsAt)) / duration);
  const y = point => 136 - (diff ? 119 * (point.amount - auction.startingPrice) / diff : 0);
  const path = points.map((point, i) => i ? 'H' + x(point) + 'V' + y(point) : 'M12 136').join(' ');
  const index = Math.min(points.length - 1, selection ?? points.length - 1);
  const point = points[index];
  return <figure className="price-chart">
    <figcaption>Evoluția prețului · +{(100 * diff / auction.startingPrice).toLocaleString('ro-RO', { maximumFractionDigits: 1 })}%</figcaption>
    <p>Oferte publice · {bids.length} &nbsp; Participanți cu oferte publice · {new Set(bids.map(b => b.bidderId)).size}</p>
    <svg viewBox="0 0 520 150" role="img" aria-label={'Preț de la ' + money(auction.startingPrice) + ' la ' + money(last.amount)}>
      <path d="M12 17H508M12 76H508M12 136H508" stroke="currentColor" opacity=".18" />
      <path d={path} fill="none" stroke="currentColor" strokeWidth="3" strokeLinejoin="round" />
      <circle cx={x(point)} cy={y(point)} r="6" fill="currentColor" />
    </svg>
    <div className="chart-axis"><small>{new Date(auction.startsAt).toLocaleTimeString('ro-RO')}</small>
      <small>{new Date(last.createdAt).toLocaleTimeString('ro-RO')}</small></div>
    <input type="range" min="0" max={points.length - 1} aria-label="Explorează ofertele" value={index}
      onChange={e => setSelection(Number(e.target.value) === points.length - 1 ? null : Number(e.target.value))} />
    <p>{index ? 'Oferta ' + index : 'Pornire'} · <strong>{money(point.amount)}</strong> · {new Date(point.createdAt).toLocaleString('ro-RO')}</p>
    {selection != null && <button className="market-link" onClick={() => setSelection(null)}>Ultima ofertă</button>}
  </figure>;
}
