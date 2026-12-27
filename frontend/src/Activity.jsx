import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Bell, Check, CheckCheck, Gavel, Trophy } from 'lucide-react';
import { useAuth } from './auth/AuthContext.jsx';
import { activityApi, auctionApi } from './auth/api.js';

const pageSize = 20;
const date = (value) => new Date(value).toLocaleString('ro-RO', { dateStyle: 'medium', timeStyle: 'short' });
const price = (amount, currency) => new Intl.NumberFormat('ro-RO', { style: 'currency', currency }).format(amount);

function useActivity(load, query) {
  const { user } = useAuth();
  const [revision, setRevision] = useState(0);
  const [result, setResult] = useState(null);
  const key = user ? user.id + ':' + query : null;
  useEffect(() => {
    if (!key) {
      setResult(null);
      return;
    }
    let pending;
    async function update() {
      pending?.abort();
      const controller = new AbortController();
      pending = controller;
      try {
        const data = await load(query, { signal: controller.signal });
        if (!controller.signal.aborted) setResult({ key, data });
      } catch {
        if (!controller.signal.aborted) setResult((old) => ({
          key, data: old?.key === key ? old.data : undefined, failed: true,
        }));
      }
    }
    const refreshVisible = () => { if (!document.hidden) update(); };
    update();
    const timer = setInterval(refreshVisible, 20000);
    document.addEventListener('visibilitychange', refreshVisible);
    return () => {
      pending?.abort();
      clearInterval(timer);
      document.removeEventListener('visibilitychange', refreshVisible);
    };
  }, [key, query, revision, load]);
  return { ...(result?.key === key ? result : {}), refresh: () => setRevision((n) => n + 1) };
}

const loadCount = (_, options) => activityApi.unread(options);
export function useUnreadCount() {
  return useActivity(loadCount, '');
}

export function NotificationLink({ count, className }) {
  return <Link to="/notificari" className={className}>
    <Bell size={18} aria-hidden="true" /> Notificări
    {count > 0 && <span className="unread-count" aria-label={count === 1 ? '1 necitită' : count + ' necitite'}>{count}</span>}
  </Link>;
}

function ActivityList({ result, page, setPage, empty, children }) {
  const { data, failed, refresh } = result;
  return <>
    {failed && <div className="notice error" role="alert">Nu am putut actualiza datele.
      <button className="market-link" type="button" onClick={refresh}>Încearcă din nou</button>
    </div>}
    {!data && !failed && <p role="status">Se încarcă…</p>}
    {data && (data.length
      ? <ul className="activity-list">{data.slice(0, pageSize).map(children)}</ul>
      : <p className="market-panel">{empty}</p>)}
    {(page > 0 || data?.length > pageSize) && <nav className="listing-actions" aria-label="Paginare">
      <button className="primary-button" disabled={!page} onClick={() => setPage(page - 1)}>Înapoi</button>
      Pagina {page + 1}
      <button className="primary-button" disabled={!data || data.length <= pageSize} onClick={() => setPage(page + 1)}>Înainte</button>
    </nav>}
  </>;
}

function auctionStatus(item, selling, userId) {
  if (item.status === 'CANCELLED') return 'Anulată';
  if (item.status === 'SCHEDULED') return 'Programată';
  if (item.status === 'ENDED') {
    if (!item.winnerId) return 'Încheiată fără câștigător';
    if (selling) return 'Vândut';
    return item.winnerId === userId ? 'Ai câștigat' : 'Nu ai câștigat';
  }
  if (selling) return 'În desfășurare';
  return item.myBid === item.currentPrice ? 'Conduci licitația' : 'Ai fost supralicitat';
}

function BidHistory({ item, userId }) {
  const [open, setOpen] = useState(false);
  const [bids, setBids] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (!open) return;
    const controller = new AbortController();
    setFailed(false);
    setBids(null);
    auctionApi.bids(item.listingId, { signal: controller.signal }).then(
      (history) => {
        if (!controller.signal.aborted) setBids(history.filter((bid) => bid.bidderId === userId));
      },
      () => { if (!controller.signal.aborted) setFailed(true); },
    );
    return () => controller.abort();
  }, [open, item.listingId, item.myBid, userId]);

  return <div className="activity-history">
    <button className="market-link" type="button" aria-expanded={open} onClick={() => setOpen(!open)}>
      {open ? 'Ascunde ofertele mele' : 'Vezi ofertele mele'}
    </button>
    {open && (failed ? <p role="alert">Nu am putut încărca ofertele.</p> : !bids
      ? <p role="status">Se încarcă…</p>
      : <ol>{bids.map((bid) => <li key={bid.id}>{price(bid.amount, item.currency)} · {date(bid.createdAt)}</li>)}</ol>)}
  </div>;
}

const roles = { ALL: 'Toate', BIDDER: 'Ofertele mele', SELLER: 'Publicate de mine' };
export function MyAuctions() {
  const { user } = useAuth();
  const [role, setRole] = useState('ALL');
  const [page, setPage] = useState(0);
  const result = useActivity(activityApi.auctions, `?role=${role}&limit=${pageSize + 1}&offset=${page * pageSize}`);
  useEffect(() => { document.title = 'Licitațiile mele · Piața'; }, []);

  return <>
    <div className="market-heading"><h1>Licitațiile mele</h1>
      <Link to="/anunturi" className="market-link">Vezi anunțurile</Link>
    </div>
    <div className="activity-filter" role="group" aria-label="Tipul participării">
      {Object.entries(roles).map(([key, label]) => <button key={key} type="button" aria-pressed={role === key}
        onClick={() => { setRole(key); setPage(0); }}>{label}</button>)}
    </div>
    <ActivityList result={result} page={page} setPage={setPage} empty="Nu ai licitații în această secțiune.">
      {(item) => {
        const selling = item.sellerId === user.id;
        const won = item.winnerId === user.id;
        const scheduled = item.status === 'SCHEDULED';
        const ended = item.status === 'ENDED';
        const label = scheduled ? 'Începe' : ended ? 'Încheiată' : 'Se încheie';
        return <li className="market-panel activity-row" key={item.listingId}>
          <div>
            <span className="activity-label">{selling ? 'Vânzător' : 'Participant'} · {item.bidCount} {item.bidCount === 1 ? 'ofertă' : 'oferte'}</span>
            <h2><Link className="market-link" to={`/anunturi/${item.listingId}`}>{item.title}</Link></h2>
            {item.status !== 'CANCELLED' && <p>{label} pe {date(scheduled ? item.startsAt : item.endsAt)}</p>}
            {item.myBid != null && <p>Oferta ta maximă <strong>{price(item.myBid, item.currency)}</strong></p>}
            {item.myBid != null && <BidHistory item={item} userId={user.id} />}
          </div>
          <div className="activity-summary">
            <span className="activity-label">{won ? <Trophy size={17} /> : <Gavel size={17} />}
              {auctionStatus(item, selling, user.id)}</span>
            <p>{item.currentPrice == null ? 'Preț de pornire' : 'Oferta maximă'}</p>
            <strong>{price(item.currentPrice ?? item.startingPrice, item.currency)}</strong>
          </div>
        </li>;
      }}
    </ActivityList>
  </>;
}

export function Notifications({ unread }) {
  const [page, setPage] = useState(0);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(false);
  const result = useActivity(activityApi.notifications, `?limit=${pageSize + 1}&offset=${page * pageSize}`);
  useEffect(() => { document.title = 'Notificări · Piața'; }, []);

  async function mark(id) {
    setBusy(true);
    setFailure(false);
    try {
      await activityApi.read(id);
      result.refresh();
      unread.refresh();
    } catch { setFailure(true); }
    finally { setBusy(false); }
  }

  return <>
    <div className="market-heading"><h1>Notificări</h1>
      <button type="button" className="primary-button" onClick={() => mark()}
        disabled={busy || (!unread.data && !result.data?.some((item) => !item.readAt))}>
        <CheckCheck size={18} /> Marchează toate ca citite
      </button>
    </div>
    {failure && <p role="alert" className="notice error">Nu am putut marca notificările ca citite. Încearcă din nou.</p>}
    <ActivityList result={result} page={page} setPage={setPage}
      empty="Aici vei afla dacă ai fost supralicitat sau ai câștigat o licitație.">
      {(item) => <li key={item.id} className="market-panel activity-row" data-unread={!item.readAt}>
        <div>
          <span className="activity-label">{!item.readAt && 'Necitită · '}{date(item.createdAt)}</span>
          <h2>{item.type === 'WON' ? 'Ai câștigat licitația' : 'Ai fost supralicitat'}</h2>
          <p><Link className="market-link" to={`/anunturi/${item.listingId}`}>{item.title}</Link> · {price(item.amount, item.currency)}</p>
        </div>
        {!item.readAt && <button className="activity-read" type="button" disabled={busy} onClick={() => mark(item.id)}>
          <Check size={17} /> Marchează ca citită
        </button>}
      </li>}
    </ActivityList>
  </>;
}
