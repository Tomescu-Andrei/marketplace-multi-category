import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ArrowRight, ArrowUpRight, BookOpen, Boxes, ChevronLeft, ChevronRight, Clock3, Cpu, Eye, Gamepad2, Gavel,
  HardDrive, Heart, Laptop, MemoryStick, MessagesSquare, Microchip, Monitor, PackageOpen, Plus, RefreshCw, Search,
  ShoppingBag, Sparkles, Tag, TriangleAlert, Video } from 'lucide-react';
import { overviewApi, tradingApi } from './auth/api.js';
import { useAuth } from './auth/AuthContext.jsx';
import { FavoriteButton, useFavoriteIds } from './listings/Favorites.jsx';
import './Overview.css';

const categories = {
  electronics: [Laptop, 'Electronice'], books: [BookOpen, 'Cărți'], 'game-consoles': [Gamepad2, 'Console'],
  'graphics-cards': [Video, 'Plăci video'], monitors: [Monitor, 'Monitoare'], ram: [MemoryStick, 'Memorie RAM'],
  processors: [Cpu, 'Procesoare'], motherboards: [Microchip, 'Plăci de bază'], ssds: [HardDrive, 'SSD-uri'],
};
const money = (value, currency) => new Intl.NumberFormat('ro-RO', {
  style: 'currency', currency, currencyDisplay: 'code', minimumFractionDigits: 0, maximumFractionDigits: 2,
}).format(value);

function useFeed(load, key, poll = false) {
  const [revision, setRevision] = useState(0);
  const [result, setResult] = useState({});
  useEffect(() => {
    if (key == null) return;
    const controller = new AbortController();
    let timer;
    async function update() {
      const options = { signal: controller.signal };
      try {
        const data = await load(key, options);
        if (!controller.signal.aborted) setResult({ key, data });
      } catch {
        if (!controller.signal.aborted) setResult(prev => ({ key, failed: true, data: prev.key === key ? prev.data : null }));
      }
      if (poll && !controller.signal.aborted) timer = setTimeout(update, 30000);
    }
    update();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [key, revision, load, poll]);
  return { ...(result.key === key && result), refresh: () => setRevision(n => n + 1) };
}

function Retry({ feed }) {
  return <div role="alert" className="notice error"><TriangleAlert size={18} />
    Datele nu au putut fi actualizate. <button className="market-link" onClick={feed.refresh}>Reîncearcă</button></div>;
}

function SectionTitle({ title, link, to, icon: Icon }) {
  return <div className="overview-title"><h2>{Icon && <Icon aria-hidden="true" size={22} />}{title}</h2>
    {to && <Link to={to}>{link} <ArrowRight size={16} /></Link>}</div>;
}

function Deadline({ end }) {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  const s = Math.max(0, Math.ceil((Date.parse(end) - now) / 1000));
  const parts = [Math.floor(s / 3600) % 24, Math.floor(s / 60) % 60, s % 60].map(v => String(v).padStart(2, '0'));
  return <time className="find-time" dateTime={end}><Clock3 size={14} />{s
    ? (s >= 86400 ? Math.floor(s / 86400) + 'z ' : '') + parts.join(':') : 'Încheiere'}</time>;
}

function Cards({ entries, types }) {
  const marks = useFavoriteIds(entries.map(({ listing }) => listing.id));
  return <ul className="find-grid">{entries.map(({ listing, currentPrice, endsAt, bids, basedOn }) => {
    const type = types.get(listing.categoryId);
    const [Icon, label] = categories[type?.slug] ?? [Boxes, type?.name ?? 'Piața'];
    const auction = listing.listingType === 'AUCTION';
    const price = currentPrice ?? listing.price ?? listing.auctionStartingPrice;
    return <li key={listing.id} className="find-card">
      <Link to={'/anunturi/' + listing.id} aria-label={listing.title}>
        <div className={'find-image tone-' + (listing.categoryId % 5)}>
          {listing.imageUrls?.[0] ? <img src={listing.imageUrls[0]} alt="" loading="lazy" /> : <Icon size={64} strokeWidth={1.2} />}
          {endsAt && <Deadline end={endsAt} />}
        </div>
        <div className="find-copy">
          <small>{label}{auction && ' · Licitație'}</small>
          <h3>{listing.title}</h3>
          <div>{price != null && <strong>{auction && currentPrice == null && 'De la '}{money(price, listing.currency)}</strong>}
            {bids != null && <small>{bids} {bids === 1 ? 'ofertă' : 'oferte'}</small>}</div>
          {basedOn && <small className="find-reason">Similar cu „{basedOn}”</small>}
        </div>
      </Link>
      {marks.saved && <FavoriteButton listing={listing} saved={marks.saved.includes(listing.id)} onChange={marks.update} />}
    </li>;
  })}</ul>;
}

const loadHome = (_, options) => overviewApi.home(options);

export function Home() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const feed = useFeed(loadHome, 'home', true);
  const personal = useFeed(tradingApi.suggestions, user?.id);
  const { categories: items = [], auctions = [], latest = [] } = feed.data ?? {};
  const types = new Map(items.map(item => [item.id, item]));
  const featured = new Set(auctions.map(item => item.listing.id));
  const picks = (personal.data ?? []).filter(item => !featured.has(item.listing.id)).slice(0, 4);
  const recent = latest.filter(item => !picks.some(pick => pick.listing.id === item.id));
  useEffect(() => { document.title = 'Piața · Anunțuri și licitații'; }, []);
  return <div className="overview home">
    <section className="home-hero">
      <div>
        <span className="home-kicker"><span /> Anunțuri și licitații</span>
        <h1>Lucruri bune,<br /><em>mai departe.</em></h1>
        <p>Descoperă produse la preț fix sau intră în licitație.</p>
        <form action="/anunturi" method="get" role="search" onSubmit={event => {
          event.preventDefault();
          const q = new FormData(event.currentTarget).get('q').trim();
          navigate(q ? '/anunturi?' + new URLSearchParams({ q }) : '/anunturi');
        }}>
          <Search size={20} aria-hidden="true" />
          <input type="search" name="q" maxLength={200} aria-label="Caută în Piața" placeholder="Ce cauți astăzi?" />
          <button>Caută <ArrowRight size={18} /></button>
        </form>
      </div>
      <img src="/market-finds.svg" alt="" width="560" height="390" />
    </section>
    {feed.failed && <Retry feed={feed} />}
    {!feed.data && !feed.failed && <p role="status">Se încarcă anunțurile…</p>}
    {!!items.length && <section>
      <SectionTitle title="Explorează categoriile" to="/anunturi" link="Toate anunțurile" />
      <div className="home-types">{items.map(({ id, slug, name, active }) => {
        const [Icon, label] = categories[slug] ?? [Boxes, name];
        return <Link key={id} to={'/anunturi?categoryId=' + id} className={'tone-' + (id % 5)}>
          <span><Icon size={25} aria-hidden="true" strokeWidth={1.7} /></span>
          <strong>{label}</strong><small>{active} {active === 1 ? 'anunț' : 'anunțuri'}</small>
        </Link>;
      })}</div>
    </section>}
    {!!auctions.length && <section>
      <SectionTitle title="Licitații populare" icon={Gavel} />
      <Cards entries={auctions} types={types} />
    </section>}
    {!!picks.length && <section>
      <SectionTitle title="Alese pentru tine" icon={Sparkles} to="/pentru-tine" link="Vezi recomandările" />
      <Cards entries={picks} types={types} />
    </section>}
    {!!recent.length && <section>
      <SectionTitle title="Adăugate recent" to="/anunturi" link="Vezi catalogul" />
      <Cards entries={recent.map(listing => ({ listing }))} types={types} />
    </section>}
    {feed.data && !picks.length && !latest.length && !auctions.length && <div className="home-empty">
      <PackageOpen size={32} /><h2>Fii primul care publică un anunț</h2>
      <Link to="/anunturi/nou" className="overview-action"><Plus size={18} /> Publică un anunț</Link>
    </div>}
  </div>;
}
