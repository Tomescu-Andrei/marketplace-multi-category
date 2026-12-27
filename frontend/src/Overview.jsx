import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ArrowRight, ArrowUpRight, BookOpen, Boxes, ChevronLeft, ChevronRight, Clock3, Cpu, Eye, Gamepad2, Gavel,
  HardDrive, Heart, Laptop, MemoryStick, MessagesSquare, Microchip, Monitor, PackageOpen, Plus, RefreshCw, Search,
  ShoppingBag, Sparkles, Tag, TriangleAlert, Video, Camera, Smartphone, Piano, Tv, WashingMachine,
  Bike, Shirt, Keyboard, ChevronDown, Tablet, Watch } from 'lucide-react';
import { overviewApi, tradingApi } from './auth/api.js';
import { useAuth } from './auth/AuthContext.jsx';
import { FavoriteButton, useFavoriteIds } from './listings/Favorites.jsx';
import './Overview.css';

const categoryIcons = {
  mobile: Smartphone, computers: Laptop, components: Cpu, peripherals: Keyboard, gaming: Gamepad2,
  'photo-video': Camera, 'audio-tv': Tv, appliances: WashingMachine, education: BookOpen, sports: Bike,
  music: Piano, fashion: Shirt, smartphones: Smartphone, tablets: Tablet, smartwatches: Watch,
  electronics: Laptop, books: BookOpen, 'game-consoles': Gamepad2, 'graphics-cards': Video,
  monitors: Monitor, ram: MemoryStick, processors: Cpu, motherboards: Microchip, ssds: HardDrive,
};
const categoryName = item => ({ Electronics: 'Electronice', Books: 'Cărți' })[item.name] ?? item.name;

function CategoryDirectory({ items }) {
  const groups = items.filter(item => item.parentId == null);
  const leaves = items.length - groups.length;
  return <section>
    <SectionTitle title="Explorează categoriile" to="/anunturi" link="Toate anunțurile" />
    <div className="home-types">{groups.map(item => {
      const Icon = categoryIcons[item.slug] ?? Boxes;
      return <Link key={item.id} to={'/anunturi?categoryId=' + item.id} className={'tone-' + (item.id % 5)}>
        <span><Icon size={25} aria-hidden="true" strokeWidth={1.7} /></span>
        <strong>{categoryName(item)}</strong>
        <small>{item.active} {item.active === 1 ? 'anunț' : 'anunțuri'}</small>
      </Link>;
    })}</div>
    {leaves > 0 && <details className="home-directory">
      <summary>Toate subcategoriile ({leaves}) <ChevronDown size={16} aria-hidden="true" /></summary>
      <nav aria-label="Subcategorii">{groups.map(group =>
        <div key={group.id}>
          <h3>{group.name}</h3>
          {items.filter(item => item.parentId === group.id).map(item =>
            <Link key={item.id} to={'/anunturi?categoryId=' + item.id}>
              {categoryName(item)}<small>{item.active}</small>
            </Link>)}
        </div>)}
      </nav>
    </details>}
  </section>;
}
const money = (value, currency) => new Intl.NumberFormat('ro-RO', {
  style: 'currency', currency, currencyDisplay: 'code', minimumFractionDigits: 0, maximumFractionDigits: 2,
}).format(value);
const shortDate = date => new Date(date + 'T12:00:00').toLocaleDateString('ro-RO', { day: 'numeric', month: 'short' });
const statusName = { ACTIVE: 'Activ', SOLD: 'Vândut', CLOSED: 'Închis' };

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
    const Icon = categoryIcons[type?.slug] ?? categoryIcons[types.get(type?.parentId)?.slug] ?? Boxes;
    const label = type ? categoryName(type) : 'Piața';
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
    {!!items.length && <CategoryDirectory items={items} />}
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

function Metric({ icon: Icon, label, value, note, to }) {
  const content = <><span><Icon size={18} />{label}</span><strong>{value}</strong><small>{note}</small></>;
  return to ? <Link className="metric" to={to}>{content}</Link> : <div className="metric">{content}</div>;
}

const sum = (days, field) => days.reduce((total, day) => total + day[field], 0);
function Trend({ days }) {
  const [field, setField] = useState('views');
  const [selected, setSelected] = useState(null);
  const values = days.map(day => day[field]);
  const peak = Math.max(1, ...values);
  const width = 620, h = 142, step = width / days.length;
  const index = selected ?? values.lastIndexOf(Math.max(...values));
  const label = field === 'views' ? 'Vizualizări' : 'Vânzări';
  const point = days[index];
  return <section className="dash-panel trend">
    <div className="overview-title"><h2>Activitate zilnică</h2>
      <div className="dash-switch">{[['views', 'Vizualizări'], ['sales', 'Vânzări']].map(([key, text]) =>
        <button key={key} aria-pressed={field === key} onClick={() => { setSelected(null); setField(key); }}>{text}</button>)}</div>
    </div>
    <p className="chart-detail" aria-live="polite">{shortDate(point.date)} · {label} <strong>{point[field]}</strong></p>
    <div className="trend-chart">
      <svg viewBox="0 0 620 150" preserveAspectRatio="none" aria-label={label + ' zilnice'} role="img">
        {[0, 0.5, 1].map(n => <path key={n} d={'M0 ' + (h * n + 4) + 'H620'} stroke="currentColor" opacity=".14" strokeDasharray="4 5" />)}
        {days.map((day, i) => {
          const height = values[i] / peak * h;
          return <rect key={day.date} x={(i + .13) * step} width={step * .74} y={h + 4 - Math.max(height, 2)}
            height={Math.max(height, 2)} rx={Math.min(step * .18, 5)} className={index === i ? 'chosen' : ''} />;
        })}
      </svg>
      <input type="range" min="0" max={days.length - 1} value={index} aria-label="Explorează zilele"
        aria-valuetext={shortDate(point.date) + ', ' + point[field]}
        onPointerMove={event => {
          if (event.pointerType === 'mouse') setSelected(Math.min(days.length - 1, Math.max(0,
            Math.floor((event.clientX - event.currentTarget.getBoundingClientRect().left) / event.currentTarget.clientWidth * days.length))));
        }}
        onChange={event => setSelected(Number(event.target.value))} />
    </div>
    <div className="trend-axis">{[0, Math.floor(days.length / 2), days.length - 1].map(i =>
      <span key={i}>{shortDate(days[i].date)}</span>)}</div>
  </section>;
}

function SellerRows({ data, page, setPage }) {
  return <section className="dash-panel seller-rows">
    <SectionTitle title="Performanța anunțurilor" to="/anunturi/ale-mele" link="Gestionează" />
    {!data.listings.length ? <p>Nu ai anunțuri pe această pagină.</p> : <>
      <p>Vizualizările sunt din perioada selectată. Celelalte coloane arată totalurile pentru fiecare anunț.</p>
      <table>
        <thead><tr>{['Anunț', 'Stare', 'Vizualizări', 'Salvări', 'Conversații', 'Oferte', 'Preț final'].map(head => <th key={head}>{head}</th>)}</tr></thead>
        <tbody>{data.listings.map(item => <tr key={item.id}>
          <th scope="row"><Link to={'/anunturi/' + item.id}>{item.title} <ArrowUpRight size={14} /></Link></th>
          <td data-label="Stare"><span data-state={item.status}>{statusName[item.status]}</span></td>
          <td data-label="Vizualizări">{item.views}</td><td data-label="Salvări">{item.favorites}</td>
          <td data-label="Conversații">{item.conversations}</td><td data-label="Oferte">{item.listingType === 'AUCTION' ? item.bids : '—'}</td>
          <td data-label="Preț final">{item.finalPrice != null ? money(item.finalPrice, item.currency) : '—'}</td>
        </tr>)}</tbody>
      </table>
    </>}
    {(page > 0 || data.hasMore) && <nav className="dash-pages" aria-label="Pagini statistici">
      <button disabled={!page} onClick={() => setPage(page - 1)}><ChevronLeft size={17} /> Înapoi</button>
      <span>Pagina {page + 1}</span>
      <button disabled={!data.hasMore} onClick={() => setPage(page + 1)}>Înainte <ChevronRight size={17} /></button>
    </nav>}
  </section>;
}

const loadDashboard = (key, options) => {
  const [days, page] = key.split('/').map(Number);
  return overviewApi.dashboard(days, page * 8, options);
};

export function Dashboard({ user }) {
  const [days, setDays] = useState(30);
  const [page, setPage] = useState(0);
  const feed = useFeed(loadDashboard, days + '/' + page);
  const { data } = feed;
  useEffect(() => { document.title = 'Panoul meu · Piața'; }, []);
  return <div className="overview dashboard">
    <header className="dash-heading"><div><span className="dash-eyebrow">Panoul meu</span>
      <h1>Salut, {user.displayName}!</h1></div>
      <Link to="/anunturi/nou" className="overview-action"><Plus size={18} /> Anunț nou</Link>
    </header>
    <div className="dash-quick">
      <Link to="/mesaje"><MessagesSquare /> Mesaje necitite <strong>{data?.personal.unreadMessages ?? '—'}</strong></Link>
      <Link to="/favorite"><Heart /> Favorite <strong>{data?.personal.favorites ?? '—'}</strong></Link>
      <Link to="/licitatii"><Gavel /> Licitații la care participi <strong>{data?.personal.participating ?? '—'}</strong></Link>
    </div>
    <div className="overview-title"><h2>Ca vânzător</h2>
      <div className="dash-controls"><div className="dash-switch">
        {[7, 30, 90].map(n => <button key={n} aria-pressed={days === n} onClick={() => { setDays(n); setPage(0); }}>{n} zile</button>)}
      </div>
      <button aria-label="Actualizează statisticile" onClick={feed.refresh}><RefreshCw size={17} /></button></div>
    </div>
    {feed.failed && <Retry feed={feed} />}
    {!data && !feed.failed && <p role="status">Se încarcă statisticile…</p>}
    {data && <>
      <div className="metric-grid">
        <Metric icon={Tag} label="Anunțuri active" value={data.active} note="În prezent" to="/anunturi/ale-mele" />
        <Metric icon={Heart} label="Salvări primite" value={data.saved} note="Pe anunțurile active" />
        <Metric icon={Eye} label="Vizualizări" value={sum(data.days, 'views')} note={'Ultimele ' + days + ' zile'} />
        <Metric icon={ShoppingBag} label="Produse vândute" value={sum(data.days, 'sales')} note={'Ultimele ' + days + ' zile'} />
      </div>
      <div className="dash-charts">
        <Trend days={data.days} key={days} />
        <section className="sales-total"><ShoppingBag size={25} /><h2>Valoarea vânzărilor</h2>
          <p>Ultimele {days} zile</p>
          {data.revenue.length ? data.revenue.map(entry => <div key={entry.currency}>
            <strong>{money(entry.total, entry.currency)}</strong>
            <span>{entry.sales} {entry.sales === 1 ? 'produs' : 'produse'}</span>
          </div>) : <p>Nicio vânzare în această perioadă.</p>}
          <small>Include prețurile confirmate de tine și ofertele câștigătoare din licitații.</small>
        </section>
      </div>
      <SellerRows data={data} page={page} setPage={setPage} />
      <p className="dash-note">Vizualizările se înregistrează de la activarea statisticilor pentru vizitatorii autentificați.
        Vizitele proprii sunt excluse. Zilele urmează ora României.</p>
    </>}
  </div>;
}
