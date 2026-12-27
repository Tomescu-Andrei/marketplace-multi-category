import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { useAuth } from './auth/AuthContext.jsx';
import { tradingApi, describeError } from './auth/api.js';
import './Trading.css';

const money = (amount, currency) => new Intl.NumberFormat('ro-RO', { style: 'currency', currency }).format(amount);
const date = value => new Date(value).toLocaleString('ro-RO', { dateStyle: 'medium', timeStyle: 'short' });

function Feed({ load, query, refresh = 0, poll = false, children }) {
  const [result, setResult] = useState({});
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    let timer;
    async function reload() {
      try {
        const data = await load(query, { signal: controller.signal });
        if (!controller.signal.aborted) setResult({ query, data });
      } catch (error) {
        if (!controller.signal.aborted) setResult(previous =>
          poll && previous.query === query && previous.data && (!error.status || error.status >= 500)
            ? { ...previous, stale: true } : { query, error });
      }
      if (!controller.signal.aborted && poll) timer = setTimeout(reload, 6000);
    }
    reload();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [load, query, refresh, poll, retry]);
  if (result.query !== query || (!result.data && !result.error)) return <p role="status">Se încarcă…</p>;
  if (result.error) return <p role="alert">{result.error.status === 404 ? 'Pagina nu este disponibilă.' : describeError(result.error)}
    {' '}<button className="market-link" onClick={() => setRetry(n => n + 1)}>Reîncearcă</button></p>;
  return <>{result.stale && <p role="status">Conexiune întreruptă. Reîncercăm automat.</p>}{children(result.data)}</>;
}

function Pages({ offset, setOffset, count }) {
  return (offset || count > 20) ? <nav className="listing-actions" aria-label="Paginare">
    <button className="market-link" disabled={!offset} onClick={() => setOffset(offset - 20)}>Înapoi</button>
    <button className="market-link" disabled={count <= 20} onClick={() => setOffset(offset + 20)}>Înainte</button>
  </nav> : null;
}

function Card({ item, children }) {
  return <li className="market-panel">
    <Link className="listing-card-link" to={'/anunturi/' + item.id}>
      {item.imageUrls?.[0] && <img className="listing-cover" loading="lazy" src={item.imageUrls[0]} alt="" />}
      <h2 className="market-link">{item.title}</h2>
    </Link>
    <strong>{item.price == null ? 'De la ' : ''}{money(item.price ?? item.auctionStartingPrice, item.currency)}</strong>
    {children}
  </li>;
}

export function SellerProfile() {
  const { id } = useParams();
  const [offset, setOffset] = useState(0);
  return <Feed load={tradingApi.seller} query={encodeURIComponent(id) + '?offset=' + offset}>
    {({ seller, listings }) => <>
      <header className="market-panel seller-profile">
        <span className="seller-letter" aria-hidden="true">{seller.displayName[0]?.toUpperCase()}</span>
        <div><h1>{seller.displayName}</h1><p>@{seller.username} · Membru din {new Date(seller.createdAt).toLocaleDateString('ro-RO')}
          {' · '}{seller.soldCount} {seller.soldCount === 1 ? 'produs vândut' : 'produse vândute'}</p></div>
      </header>
      <h2>Anunțuri active</h2>
      {!listings.length && <p>Nu sunt anunțuri active.</p>}
      <ul className="listing-grid">{listings.slice(0, 20).map(item => <Card key={item.id} item={item} />)}</ul>
      <Pages offset={offset} setOffset={setOffset} count={listings.length} />
    </>}
  </Feed>;
}

export function Suggestions() {
  return <section className="recommendations">
    <h1>Pentru tine</h1>
    <p>Am selectat anunțuri noi pentru tine pe baza favoritelor și a istoricului tău.</p>
    <Feed load={tradingApi.suggestions}>{items => items.length
      ? <ul className="listing-grid">{items.map(({ listing, basedOn, favorite }) =>
        <Card key={listing.id} item={listing}><p>{favorite ? 'Similar cu favoritul' : 'Ai vizualizat'} „{basedOn}”</p></Card>)}</ul>
      : <p className="market-panel">Încă nu avem potriviri. <Link className="market-link" to="/anunturi">Explorează anunțuri</Link> sau adaugă produse la favorite.</p>}
    </Feed>
  </section>;
}

export function Sell({ listing, onDone }) {
  const [confirm, setConfirm] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  async function submit(event) {
    event.preventDefault();
    if (busy) return;
    const price = Number(new FormData(event.currentTarget).get('finalPrice'));
    setBusy(true);
    try {
      await tradingApi.sell(listing.id, price);
      setConfirm(false);
      onDone();
    } catch (failure) { setError(describeError(failure)); }
    finally { setBusy(false); }
  }
  return confirm ? <form className="trade-form" onSubmit={submit}>
    <label>Preț final ({listing.currency})<input required type="number" step="0.01" min="0.01" max="999999999999.99"
      defaultValue={listing.price} name="finalPrice" /></label>
    <p>Confirmă doar după vânzare. Anunțul va fi închis definitiv. Prețul final contribuie la estimările locale agregate.</p>
    {error && <p role="alert">{error}</p>}
    <div className="listing-actions"><button disabled={busy} className="primary-button">Confirmă vânzarea</button>
      <button disabled={busy} type="button" className="market-link" onClick={() => setConfirm(false)}>Renunță</button></div>
  </form> : <button className="market-link trade-action" onClick={() => { setConfirm(true); setError(''); }}>Marchează ca vândut</button>;
}

function Composer({ send, onSent }) {
  const [body, setBody] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  async function submit(event) {
    event.preventDefault();
    if (busy || !body.trim()) return;
    setBusy(true);
    setError('');
    try {
      const result = await send(body.trim());
      setBody('');
      onSent(result);
    } catch (failure) { setError(describeError(failure)); }
    finally { setBusy(false); }
  }
  return <form className="trade-form" onSubmit={submit}>
    <label>Mesaj privat<textarea required disabled={busy} rows={3} maxLength={2000}
      value={body} onChange={event => setBody(event.target.value)} placeholder="Scrie un mesaj…" /></label>
    {error && <p role="alert">{error}</p>}
    <button className="primary-button" disabled={busy || !body.trim()}>{busy ? 'Se trimite…' : 'Trimite mesajul'}</button>
  </form>;
}

export function Contact({ listingId }) {
  const { user } = useAuth();
  const navigate = useNavigate();
  return user ? <details className="trade-action"><summary>Scrie vânzătorului</summary>
    <Composer key={user.id} send={body => tradingApi.contact(listingId, body)}
      onSent={message => navigate('/mesaje/' + message.conversationId)} /></details>
    : <p><Link className="market-link" to="/login">Autentifică-te pentru a scrie vânzătorului</Link></p>;
}

export function Inbox() {
  const [offset, setOffset] = useState(0);
  return <section><h1>Mesaje</h1>
    <Feed load={tradingApi.inbox} query={offset} poll>{rows => <>
      {!rows.length && <p className="market-panel">Nicio conversație. Poți contacta vânzătorul de pe pagina anunțului.</p>}
      <ul className="inbox-list">{rows.slice(0, 20).map(row => <li key={row.id}><Link to={'/mesaje/' + row.id} className="market-panel">
        <strong>{row.title} · @{row.otherName}</strong>
        <time dateTime={row.updatedAt}>{date(row.updatedAt)}</time>
        <span>{row.preview}</span>{row.unread > 0 && <strong>{row.unread} {row.unread === 1 ? 'necitit' : 'necitite'}</strong>}
      </Link></li>)}</ul>
      <Pages offset={offset} setOffset={setOffset} count={rows.length} />
    </>}</Feed>
  </section>;
}

function Transcript({ page, older, onOlder, onLatest }) {
  const { user } = useAuth();
  const { messages, conversation } = page;
  const last = messages[0]?.id;
  const transcript = useRef(null);
  useEffect(() => {
    const list = transcript.current;
    if (list) list.scrollTop = list.scrollHeight;
  }, [last]);
  useEffect(() => {
    if (older || !last || !conversation.unread) return;
    const mark = () => {
      if (!document.hidden) tradingApi.read(conversation.id, last).catch(() => {});
    };
    mark();
    document.addEventListener('visibilitychange', mark);
    return () => document.removeEventListener('visibilitychange', mark);
  }, [conversation.id, conversation.unread, older, last]);
  return <>
    <h1>@{conversation.otherName}</h1>
    <Link className="market-link" to={'/anunturi/' + conversation.listingId}>{conversation.title}</Link>
    <nav className="listing-actions">
      {messages.length === 50 && <button className="market-link" onClick={() => onOlder(messages.at(-1).id)}>Mesaje mai vechi</button>}
      {older && <button className="market-link" onClick={onLatest}>Mesaje recente</button>}
    </nav>
    <ol className="transcript" ref={transcript} tabIndex={0} aria-label="Istoric mesaje">{[...messages].reverse().map(message =>
      <li key={message.id} className={message.senderId === user.id ? 'mine' : ''}>
        <small>{message.senderId === user.id ? 'Tu' : '@' + conversation.otherName} · {date(message.sentAt)}</small>
        <p>{message.body}</p>
      </li>)}</ol>
    {!messages.length && <p>Ai ajuns la începutul conversației.</p>}
  </>;
}

export function Conversation() {
  const { id } = useParams();
  const [before, setBefore] = useState(null);
  const [revision, setRevision] = useState(0);
  const latest = () => { setBefore(null); setRevision(value => value + 1); };
  const key = encodeURIComponent(id);
  return <section className="market-panel conversation">
    <Link className="market-link" to="/mesaje">← Toate mesajele</Link>
    <Feed load={tradingApi.thread} query={key + (before ? '?before=' + before : '')} poll={!before} refresh={revision}>
      {page => <>
        <Transcript page={page} older={before} onOlder={setBefore} onLatest={latest} />
        <Composer send={body => tradingApi.reply(key, body)} onSent={latest} />
      </>}
    </Feed>
  </section>;
}

export function LocalEstimate({ listing, preview, askingPrice, onUsePrice }) {
  const key = JSON.stringify(preview ?? [listing.id, listing.updatedAt]);
  return <PriceComparison key={key} {...{ listing, preview, askingPrice, onUsePrice }} />;
}

function PriceComparison({ listing, preview, askingPrice, onUsePrice }) {
  const [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const auction = (listing ?? preview).listingType === 'AUCTION';
  async function estimate() {
    setBusy(true);
    setError('');
    try { setResult(preview ? await tradingApi.preview(preview) : await tradingApi.local(listing.id)); }
    catch (failure) { setResult(null); setError(failure.errors?.[0]?.message || describeError(failure)); }
    finally { setBusy(false); }
  }
  const price = Number(askingPrice ?? listing?.price);
  const currency = preview?.draft?.currency ?? listing?.currency;
  const difference = !auction && price > 0 && result?.amount > 0 ? Math.round((price / result.amount - 1) * 100) : null;
  const asking = result?.basis === 'ASKING';
  const calibrated = result?.basis === 'CALIBRATED_SALES';
  return <section className="trade-form local-estimate">
    <strong>{auction ? 'Predicție pentru finalul licitației' : 'Estimare pe piața locală'} · {currency}</strong>
    <p>{auction ? 'Comparăm cu licitații câștigate în aceeași monedă.' :
      'Folosim vânzări declarate. Când sunt prea puține, căutăm un reper în anunțurile active.'}</p>
    <button type="button" className="market-link" onClick={estimate} disabled={busy}>{busy ? 'Se compară…' : 'Calculează din date locale'}</button>
    {error && <p role="alert">{error}</p>}
    {result && <div role="status" className="price-result">{result.amount == null
      ? <p>Date insuficiente. Am găsit produse similare de la {result.sellerCount} din minimum 3 vânzători în aceeași sursă.</p>
      : <>
        <p>{asking ? 'Prețuri cerute în anunțuri active' : calibrated ? 'Vânzări ajustate pentru configurația ta'
          : auction ? 'Licitații câștigate' : 'Prețuri de vânzare declarate'} · {result.sellerCount} vânzători diferiți</p>
        <strong>{money(result.amount, result.currency)}</strong>
        {calibrated && <p>Am ajustat prețurile în lei după diferențele de valoare dintre componente în catalog, pentru aceeași stare.</p>}
        {result.lowerQuartile != null && <p>Jumătatea centrală a prețurilor {calibrated && 'ajustate '}
          se află între {money(result.lowerQuartile, result.currency)} și {money(result.upperQuartile, result.currency)}.</p>}
        {!!result.matchingAttributes?.length && <p>Coincid la majoritatea produselor — {result.matchingAttributes.join(', ')}</p>}
        {result.currentBid != null && <p>Oferta curentă stabilește limita minimă a predicției.</p>}
        {difference != null && <p className={Math.abs(difference) >= 30 ? 'price-notice' : ''}>
          {difference === 0 ? 'Prețul cerut este apropiat de reper.' : 'Prețul cerut este cu ' + Math.abs(difference) + '% ' +
            (difference > 0 ? 'peste' : 'sub') + ' reper.'}
          {Math.abs(difference) >= 30 && ' Verifică starea, accesoriile și specificațiile.'}</p>}
        <small>{asking ? 'Sumele cerute pot diferi de cele încasate.' : 'Estimare experimentală.'}
          {result.sellerCount < 5 && ' Eșantion redus.'}</small>
        {!auction && onUsePrice && currency === result.currency &&
          <button type="button" className="market-link" onClick={() => onUsePrice(String(result.amount))}>Folosește reperul local</button>}
      </>}</div>}
  </section>;
}
