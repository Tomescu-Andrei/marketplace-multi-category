import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import Field from '../components/Field.jsx';
import { useAuth } from '../auth/AuthContext.jsx';
import { activityApi, auctionApi, describeError, listingsApi } from '../auth/api.js';
import { FavoriteButton, useFavoriteIds } from './Favorites.jsx';
import ListingPhotos from './ListingPhotos.jsx';
import BookLookup, { bookFields } from './BookLookup.jsx';
import PcPartLookup from './PcPartLookup.jsx';
import ListingGallery from './ListingGallery.jsx';
import ListingValuation, { ComparableValuation, PcPartValuation } from './ListingValuation.jsx';

function useResource(load, id) {
  const [result, setResult] = useState(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    load(id, { signal: controller.signal }).then(
      (data) => { if (!controller.signal.aborted) setResult({ id, attempt, data }); },
      (error) => { if (!controller.signal.aborted) setResult({ id, attempt, error }); },
    );
    return () => controller.abort();
  }, [load, id, attempt]);

  return {
    ...(result?.id === id && result?.attempt === attempt ? result : {}),
    retry: () => setAttempt((previous) => previous + 1),
  };
}

const loadCatalog = (query, options) => listingsApi.list(options, query);
const loadMine = (query, options) => listingsApi.mine(options, query);
const loadCategories = (_, options) => listingsApi.categories(options);
const PAGE_SIZE = 20;

function Resource({ result, children }) {
  if (result.error?.status === 404) return <p role="status">Pagina solicitată nu a fost găsită.</p>;
  if (result.error) return <div role="alert" className="notice error">
    {describeError(result.error)} <button type="button" className="market-link" onClick={result.retry}>Încearcă din nou</button>
  </div>;
  if (!result.data) return <p role="status">Se încarcă…</p>;
  return children(result.data);
}

function formatPrice({ price, auctionStartingPrice, currency }) {
  if (price == null && auctionStartingPrice != null) {
    return `De la ${new Intl.NumberFormat('ro-RO', { style: 'currency', currency }).format(auctionStartingPrice)}`;
  }
  if (price == null) return 'Preț nespecificat';
  return new Intl.NumberFormat('ro-RO', { style: 'currency', currency }).format(price);
}

export function ListingCatalog({ mine = false, favorites = false }) {
  const [page, setPage] = useState(0);
  const [filters, setFilters] = useState({});
  const [filterError, setFilterError] = useState('');
  const [pendingDelete, setPendingDelete] = useState(null);
  const [failure, setFailure] = useState('');
  const [busy, setBusy] = useState(false);
  const categories = useResource(mine || favorites ? emptyCategory : loadCategories);
  const query = new URLSearchParams({ ...filters, limit: PAGE_SIZE + 1, offset: page * PAGE_SIZE });
  const listings = useResource(favorites ? activityApi.favorites : mine ? loadMine : loadCatalog, `?${query}`);
  const marks = useFavoriteIds(!favorites && listings.data ? listings.data.slice(0, PAGE_SIZE).map((row) => row.id) : []);
  const heading = favorites ? 'Favorite' : mine ? 'Anunțurile mele' : 'Anunțuri';
  useEffect(() => { document.title = `${heading} · Piața`; }, [heading]);

  function updateFavorite(id, save) {
    if (!favorites) return marks.update(id, save);
    if (page > 0 && listings.data.length === 1) setPage(page - 1);
    else listings.retry();
  }

  function applyFilters(event) {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    const min = values.get('minPrice');
    const max = values.get('maxPrice');
    if (min !== '' && max !== '' && Number(min) > Number(max)) {
      setFilterError('Prețul maxim trebuie să fie cel puțin egal cu prețul minim.');
      return;
    }
    const next = {};
    for (const [name, value] of values) {
      if (value.trim()) next[name] = value.trim();
    }
    setFilters(next);
    setFilterError('');
    setPage(0);
  }

  async function remove() {
    setBusy(true);
    setFailure('');
    try {
      await listingsApi.remove(pendingDelete.id);
      setPendingDelete(null);
      if (page > 0 && listings.data.length === 1) setPage(page - 1);
      listings.retry();
    } catch (error) {
      setFailure(error.status === 404 ? 'Anunțul nu mai este disponibil.' : describeError(error));
    } finally {
      setBusy(false);
    }
  }

  return <>
    <div className="market-heading">
      <div><h1>{heading}</h1><p>{favorites ? 'Anunțurile salvate de tine, începând cu cele mai recente.'
        : mine ? 'Editează sau șterge anunțurile publicate de tine.' : 'Cele mai noi anunțuri din Piața.'}</p></div>
      <Link className="primary-button" to="/anunturi/nou">Publică un anunț</Link>
    </div>
    {!mine && !favorites && <form className="market-panel catalog-filter" onSubmit={applyFilters} onReset={() => {
      setFilters({});
      setFilterError('');
      setPage(0);
    }}>
      <Field label="Caută după titlu" name="q" type="search" maxLength={200} placeholder="De exemplu, laptop" />
      <div className="field">
        <label htmlFor="catalog-category">Categorie</label>
        <select id="catalog-category" name="categoryId" disabled={!categories.data}>
          <option value="">Toate categoriile</option>
          {categories.data?.map(({ id, name }) => <option key={id} value={id}>{name}</option>)}
        </select>
        {categories.error && <button className="market-link" type="button" onClick={categories.retry}>Reîncarcă categoriile</button>}
      </div>
      <Field label="Preț minim (RON)" name="minPrice" type="number" min="0" max="999999999999.99" step="0.01" />
      <Field label="Preț maxim (RON)" name="maxPrice" type="number" min="0" max="999999999999.99" step="0.01" error={filterError} />
      <div className="field">
        <label htmlFor="catalog-sort">Sortează după</label>
        <select id="catalog-sort" name="sort">
          <option value="NEWEST">Cele mai noi</option>
          <option value="OLDEST">Cele mai vechi</option>
          <option value="PRICE_ASC">Preț crescător (RON)</option>
          <option value="PRICE_DESC">Preț descrescător (RON)</option>
        </select>
      </div>
      <div className="listing-actions">
        <button className="primary-button" type="submit">Caută</button>
        <button className="market-link" type="reset">Resetează filtrele</button>
      </div>
    </form>}
    <Resource result={listings}>{(items) => <>
      {marks.failed && <button className="market-link" type="button" onClick={marks.retry}>Reîncarcă favoritele</button>}
      {items.length ? <ul className="listing-grid">
      {items.slice(0, PAGE_SIZE).map((listing) => <li key={listing.id} className="market-panel">
        <Link className="listing-card-link" to={`/anunturi/${listing.id}`}>
          {listing.imageUrls?.[0] && <img className="listing-cover" src={listing.imageUrls[0]} alt="" loading="lazy" />}
          <h2 className="market-link">{listing.title}</h2>
        </Link>
        <p className="listing-preview">{listing.description}</p>
        <strong>{formatPrice(listing)}</strong>
        {(favorites || marks.saved) && <FavoriteButton listing={listing}
          saved={favorites || marks.saved.includes(listing.id)} onChange={updateFavorite} />}
        {mine && listing.listingType !== 'AUCTION' && <div className="listing-actions">
          <Link className="primary-button" to={`/anunturi/${listing.id}/editeaza`}>Editează</Link>
          <button className="danger-button" type="button" disabled={busy} onClick={() => {
            setFailure('');
            setPendingDelete(listing);
          }}>Șterge</button>
        </div>}
        {mine && listing.listingType === 'AUCTION' && <p className="auction-live-status">Licitația nu poate fi modificată sau ștearsă după publicare.</p>}
        {pendingDelete?.id === listing.id && <div className="delete-confirm">
          <p>Ștergi definitiv „{listing.title}” și pozele lui?</p>
          {failure && <p role="alert">{failure}</p>}
          <div className="listing-actions">
            <button className="danger-button" type="button" disabled={busy} onClick={remove}>Confirmă ștergerea</button>
            <button className="market-link" type="button" disabled={busy} onClick={() => setPendingDelete(null)}>Anulează</button>
          </div>
        </div>}
      </li>)}
      </ul> : favorites ? <p className="market-panel">Nu ai salvat încă niciun anunț. <Link className="market-link" to="/anunturi">Vezi anunțurile</Link></p>
        : <p className="market-panel">Nu sunt anunțuri de afișat aici.</p>}
      {(page > 0 || items.length > PAGE_SIZE) && <nav className="listing-actions" aria-label="Paginare">
        <button className="primary-button" type="button" disabled={page === 0 || busy} onClick={() => { setPendingDelete(null); setPage(page - 1); }}>Înapoi</button>
        <span>Pagina {page + 1}</span>
        <button className="primary-button" type="button" disabled={items.length <= PAGE_SIZE || busy} onClick={() => { setPendingDelete(null); setPage(page + 1); }}>Înainte</button>
      </nav>}
    </>}</Resource>
  </>;
}

export function ListingDetail() {
  const { id } = useParams();
  const listing = useResource(listingsApi.find, id);
  const marks = useFavoriteIds(listing.data ? [listing.data.id] : []);
  useEffect(() => { document.title = listing.data ? `${listing.data.title} · Piața` : 'Detalii anunț · Piața'; }, [listing.data]);

  return <>
    <Link className="market-link" to="/anunturi">← Toate anunțurile</Link>
    <Resource result={listing}>{(item) => <article className="market-panel listing-detail">
      <h1>{item.title}</h1>
      {marks.failed && <button className="market-link" type="button" onClick={marks.retry}>Reîncarcă favoritele</button>}
      {marks.saved && <FavoriteButton key={`favorite-${item.id}`} listing={item} saved={marks.saved.includes(item.id)} onChange={marks.update} />}
      <p><strong>{formatPrice(item)}</strong> · {item.listingType === 'AUCTION' ? 'Licitație' : 'Preț fix'}</p>
      {item.imageUrls?.length > 0 && <ListingGallery key={`gallery-${item.id}`} title={item.title} images={item.imageUrls} />}
      <p className="listing-description">{item.description}</p>
      {item.listingType === 'AUCTION' && <AuctionPanel key={item.id} listing={item} />}
      <ListingAttributes listing={item} />
    </article>}</Resource>
  </>;
}

function AuctionPanel({ listing }) {
  const { user, refresh } = useAuth();
  const [auction, setAuction] = useState(null);
  const [bids, setBids] = useState([]);
  const [amount, setAmount] = useState('');
  const [failure, setFailure] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    const load = async () => {
      try {
        const [details, history] = await Promise.all([auctionApi.get(listing.id), auctionApi.bids(listing.id)]);
        if (active) { setAuction(details); setBids(history); }
      } catch (error) {
        if (active) setFailure(error.status === 404 ? 'Licitația nu este configurată.' : describeError(error));
      }
    };
    load();
    let socket;
    if (typeof WebSocket !== 'undefined') {
      const scheme = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
      socket = new WebSocket(`${scheme}//${window.location.host}/ws/auctions/${encodeURIComponent(listing.id)}`);
      socket.onmessage = (message) => {
        try {
          const event = JSON.parse(message.data);
          if (event.auction) setAuction(event.auction);
          if (event.type === 'bid') auctionApi.bids(listing.id).then(setBids).catch(() => {});
        } catch { /* Keep the last valid view if a push message is malformed. */ }
      };
    }
    return () => { active = false; socket?.close(); };
  }, [listing.id]);

  const status = auction?.status;
  const transitionAt = status === 'SCHEDULED' ? auction.startsAt : status === 'OPEN' ? auction.endsAt : null;

  useEffect(() => {
    const transitionTime = Date.parse(transitionAt);
    if (!Number.isFinite(transitionTime)) return;
    const controller = new AbortController();
    let timer;

    function scheduleCheck() {
      const remaining = transitionTime - Date.now();
      // Cap long timers so auctions scheduled weeks ahead still use a safe delay.
      timer = setTimeout(checkStatus, Math.min(Math.max(1000, remaining), 24 * 60 * 60 * 1000));
    }

    async function checkStatus() {
      if (Date.now() >= transitionTime) {
        try {
          const details = await auctionApi.get(listing.id, { signal: controller.signal });
          if (controller.signal.aborted) return;
          if (details.status !== status) {
            setAuction(details);
            return;
          }
        } catch { /* Retry once the backend is reachable again. */ }
      }
      if (!controller.signal.aborted) scheduleCheck();
    }

    scheduleCheck();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [listing.id, status, transitionAt]);

  async function submit(event) {
    event.preventDefault();
    setBusy(true);
    setFailure('');
    try {
      await auctionApi.bid(listing.id, Number(amount));
      setAmount('');
      setBids(await auctionApi.bids(listing.id));
      setAuction(await auctionApi.get(listing.id));
    } catch (error) {
      setFailure(error.status === 401 ? 'Autentifică-te pentru a licita.' : error.status === 409
        ? 'Oferta nu a fost acceptată. Actualizează licitația și încearcă din nou.' : describeError(error));
      if (error.status === 401) await refresh({ background: true });
    } finally { setBusy(false); }
  }

  if (failure && !auction) return <p className="notice error" role="alert">{failure}</p>;
  if (!auction) return <p role="status">Se încarcă licitația.</p>;
  const canBid = auction.status === 'OPEN' && user && user.id !== auction.sellerId;
  const money = (value) => new Intl.NumberFormat('ro-RO', { style: 'currency', currency: listing.currency }).format(value);
  return <section className="market-panel auction-panel" aria-label="Licitația">
    <h2>Licitație: {auction.status === 'SCHEDULED' ? 'programată' : auction.status === 'OPEN' ? 'activă' : auction.status === 'ENDED' ? 'încheiată' : 'anulată'}</h2>
    <dl className="account-details">
      <div><dt>Oferta de pornire</dt><dd>{money(auction.startingPrice)}</dd></div>
      <div><dt>Oferta curentă</dt><dd>{auction.currentPrice == null ? 'Nicio ofertă' : money(auction.currentPrice)}</dd></div>
      {status === 'SCHEDULED' && <div><dt>Începe la</dt><dd>{new Date(auction.startsAt).toLocaleString('ro-RO')}</dd></div>}
      <div><dt>Se încheie</dt><dd>{new Date(auction.endsAt).toLocaleString('ro-RO')}</dd></div>
      {auction.winnerId && <div><dt>Câștigător (ID cont)</dt><dd>{auction.winnerId}</dd></div>}
    </dl>
    {canBid && <form className="auction-bid-form" onSubmit={submit}>
      <Field label={`Oferta ta (${listing.currency})`} type="number" min="0.01" max="999999999999.99" step="0.01"
        value={amount} onChange={(event) => setAmount(event.target.value)} required />
      <button className="primary-button" type="submit" disabled={busy}>{busy ? 'Se trimite oferta…' : 'Licitează'}</button>
    </form>}
    {auction.status === 'OPEN' && !user && <p><Link className="market-link" to="/login">Autentifică-te</Link> pentru a licita.</p>}
    {auction.status === 'OPEN' && user?.id === auction.sellerId && <p>Poți urmări ofertele aici. Vânzătorul nu poate licita la propriul anunț.</p>}
    {failure && <p className="notice error" role="alert">{failure}</p>}
    <h3>Istoric oferte</h3>
    {bids.length ? <ol className="auction-bids">{bids.map((bid) => <li key={bid.id}>
      {money(bid.amount)} — cont {bid.bidderId}, {new Date(bid.createdAt).toLocaleString('ro-RO')}
    </li>)}</ol> : <p>Nu au fost plasate oferte.</p>}
    <p className="auction-live-status">Ofertele și starea se actualizează în timp real.</p>
  </section>;
}

function ListingAttributes({ listing }) {
  const category = useResource(listingsApi.category, listing.categoryId);
  const values = Object.entries(listing.attributes ?? {}).filter(([, value]) => value != null);
  const names = new Map(category.data?.attributes.map(({ code, name }) => [code, name]));

  return <>
    {category.data && <p>Categorie: {category.data.name}</p>}
    {values.length > 0 && <dl className="account-details">
      {values.map(([code, value]) => <div key={code}>
        <dt>{names.get(code) ?? code}</dt>
        <dd>{typeof value === 'boolean' ? (value ? 'Da' : 'Nu') : String(value)}</dd>
      </div>)}
    </dl>}
    {category.data?.slug === 'electronics' && <ListingValuation key={listing.id} listing={listing} />}
    {category.data?.attributes.some(({ code }) => code === 'part_condition') &&
      <PcPartValuation key={listing.id} listing={listing} />}
    {category.data?.slug === 'books' && <ComparableValuation key={listing.id} listing={listing} book />}
    {category.data?.slug === 'game-consoles' && <ComparableValuation key={listing.id} listing={listing} />}
  </>;
}

const partLimits = {
  age_months: [0, 600, 1],
  screen_inches: [1, 200, 'any'], width_px: [1, 32768, 1], height_px: [1, 32768, 1],
  refresh_hz: [1, 2000, 1], modules: [1, 64, 1], module_gb: [1, 2048, 1], speed_mts: [1, 50000, 1],
  core_count: [1, 512, 1], base_clock_ghz: [0.1, 15, 'any'], tdp_w: [1, 1000, 1],
  memory_slots: [1, 64, 1], max_memory_gb: [1, 65536, 1], capacity_gb: [1, 262144, 1],
};

function AttributeField({ definition, value, suggestions, control }) {
  const { name, code, required, dataType } = definition;
  const input = control ?? { defaultValue: value ?? '' };
  if (code === 'part_model') return <Field label={name} name="attributes.part_model" required={required}
    {...input} maxLength={100} hint="Scrie modelul fără marcă pentru comparația cu anunțurile locale." />;
  if (suggestions?.length) return <>
    <Field label={name} name={`attributes.${code}`} list={`suggestions-${code}`} required={required}
      {...input} maxLength={100}
      hint={code === 'brand' ? undefined : 'Alege o sugestie pentru estimarea AI sau introdu altă valoare.'} />
    <datalist id={`suggestions-${code}`}>{suggestions.map(label => <option key={label} value={label} />)}</datalist>
  </>;
  if (Object.hasOwn(partLimits, code)) {
    const [min, max, step] = partLimits[code];
    return <Field label={name} name={`attributes.${code}`} type="number" min={min} max={max} step={step}
      required={required} {...input}
      hint={code === 'age_months' ? 'Opțional. Comparăm ofertele cu o vechime apropiată (±6 luni).'
        : code === 'capacity_gb' ? 'Pentru un SSD de 1 TB, introdu 1000 GB.' : undefined} />;
  }
  const options = code === 'part_condition' ? ['Nouă', 'Ca nouă', 'Bună', 'Uzată', 'Defectă']
    : code === 'book_condition' ? ['Uzată', 'Bună', 'Foarte bună', 'Ca nouă'] : code === 'console_model' ? ['PS5 Disc','PS5 Digital','PS5 Slim Disc','PS5 Slim Digital',
    'Xbox Series X 1TB','Xbox Series S 512GB','Nintendo Switch Lite Gray','Nintendo Switch OLED White']
    : code === 'console_condition' ? ['Ca nouă','Bună','Uzată','Defectă'] : null;
  if (options) return <div className="field"><label htmlFor={code}>{name}</label>
    <select id={code} name={`attributes.${code}`} required={required} {...input}>
      <option value="">Alege</option>{[...new Set([...options, ...(value ? [value] : [])])].map(v => <option key={v}>{v}</option>)}
    </select></div>;
  if (code === 'controller_count') return <Field label={name} name={`attributes.${code}`} type="number"
    min="0" max="16" step="1" required defaultValue={value ?? 1} />;
  if (dataType === 'BOOLEAN') return <div className="field">
    <label htmlFor={`attribute-${code}`}>{name}</label>
    <select id={`attribute-${code}`} name={`attributes.${code}`} required={required} defaultValue={String(value ?? '')}>
      <option value="">{required ? 'Alege o opțiune' : 'Nespecificat'}</option>
      <option value="true">Da</option>
      <option value="false">Nu</option>
    </select>
  </div>;
  return <Field label={name} name={`attributes.${code}`} required={required} {...input}
    type={dataType === 'NUMBER' ? 'number' : 'text'} step={dataType === 'NUMBER' ? 'any' : undefined}
    maxLength={dataType === 'TEXT' ? 1000 : undefined} />;
}

export function EditListing() {
  const { id } = useParams();
  const { user } = useAuth();
  const listing = useResource(listingsApi.find, id);
  return <Resource result={listing}>{(item) => item.sellerId === user.id
    ? item.listingType === 'AUCTION'
      ? <p className="market-panel" role="status">Termenii și descrierea licitației nu pot fi modificați după publicare.</p>
      : <ListingForm key={id} existing={item} />
    : <p role="alert">Poți edita doar anunțurile tale.</p>}</Resource>;
}

function partDraft(category, values, currency, listingId) {
  const attributes = {};
  for (const { code, required, dataType } of category.attributes) {
    const raw = String(values[code] ?? '').trim();
    if (!raw && required) return null;
    if (raw) attributes[code] = dataType === 'NUMBER' ? Number(raw) : raw;
  }
  return { categoryId: category.id, currency, listingId, attributes };
}

export function ListingForm({ existing }) {
  const navigate = useNavigate();
  const { refresh } = useAuth();
  const categories = useResource(loadCategories);
  const [categoryId, setCategoryId] = useState(existing ? String(existing.categoryId) : '');
  const [listingType, setListingType] = useState(existing?.listingType ?? 'FIXED_PRICE');
  const category = useResource(categoryId ? listingsApi.category : emptyCategory, categoryId);
  const isBook = category.data?.slug === 'books' && category.data.attributes.some(({ code }) => code === 'isbn');
  const [manual, setManual] = useState({ ...existing?.attributes, title: existing?.title });
  const [metadata, setMetadata] = useState({});
  const original = Number(categoryId) === existing?.categoryId ? existing.attributes : undefined;

  function editable(code) {
    return {
      value: manual[code] ?? metadata[code] ?? '',
      onChange: (event) => setManual({ ...manual, [code]: event.target.value }),
    };
  }

  function applyBookDetails(details) {
    setMetadata(details);
    // A seller may deliberately clear a saved field to request a new suggestion.
    setManual((current) => {
      const next = { ...current };
      for (const [code, value] of Object.entries(details)) {
        if (value != null && typeof next[code] === 'string' && !next[code].trim()) {
          delete next[code];
        }
      }
      return next;
    });
  }
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const [photos, setPhotos] = useState(() => (existing?.imageUrls ?? []).map((url, index) => ({
    id: url, url, name: `Poza ${index + 1}`, position: Number(url.split('/').at(-1)),
  })));
  const [photosChanged, setPhotosChanged] = useState(false);
  const heading = existing ? 'Editează anunțul' : 'Publică un anunț';
  const currency = existing?.currency ?? 'RON';
  const [price, setPrice] = useState(String(existing?.price ?? ''));
  const isPart = category.data?.attributes.some(({ code }) => code === 'part_condition');
  const draft = isPart && partDraft(category.data, manual, currency, existing?.id);
  useEffect(() => { document.title = `${heading} · Piața`; }, [heading]);

  async function submit(event) {
    event.preventDefault();
    if (busy || !category.data) return;
    const fields = new FormData(event.currentTarget);
    const attributes = {};
    for (const { code, name, dataType, required } of category.data.attributes) {
      const value = fields.get(`attributes.${code}`).trim();
      if (!value) {
        if (!required) continue;
        setFailure({ message: `Completează câmpul „${name}”.` });
        return;
      }
      attributes[code] = dataType === 'NUMBER' ? Number(value) : dataType === 'BOOLEAN' ? value === 'true' : value;
    }
    const title = fields.get('title').trim();
    const description = fields.get('description').trim();
    if (!title || !description) {
      setFailure({ message: 'Completează titlul și descrierea.' });
      return;
    }

    setBusy(true);
    setFailure(null);
    try {
      const payload = {
        categoryId: Number(categoryId), title, description, listingType,
        price: listingType === 'FIXED_PRICE' && fields.get('price') !== '' ? Number(fields.get('price')) : null,
        currency, attributes,
      };
      if (listingType === 'AUCTION') {
        payload.startsAt = new Date(fields.get('startsAt')).toISOString();
        payload.endsAt = new Date(fields.get('endsAt')).toISOString();
        payload.startingPrice = Number(fields.get('startingPrice'));
        payload.reservePrice = fields.get('reservePrice') === '' ? null : Number(fields.get('reservePrice'));
        payload.minimumIncrement = Number(fields.get('minimumIncrement'));
      }
      const listing = existing
        ? await listingsApi.update(existing.id, payload, photosChanged ? photos : null)
        : photos.length
        ? await listingsApi.create(payload, photos.map(({ file }) => file))
        : await listingsApi.create(payload);
      navigate(`/anunturi/${listing.id}`, { replace: true });
    } catch (error) {
      if (error.status === 401) {
        setFailure({ message: 'Sesiunea ta a expirat. Autentifică-te din nou.' });
        await refresh({ background: true });
      } else {
        const message = error.status === 404 ? 'Anunțul sau categoria nu mai este disponibilă.'
          : error.status === 413 ? 'Fișierele depășesc limita de încărcare.' : describeError(error);
        setFailure({ message, fields: error.errors });
      }
    } finally {
      setBusy(false);
    }
  }

  return <section className="market-panel listing-form">
    <h1>{heading}</h1>
    <p>Completează detaliile produsului și stabilește prețul.</p>
    <Resource result={categories}>{(items) => items.length ? <form onSubmit={submit} aria-busy={busy}>
      <fieldset disabled={busy}>
        <div className="field">
          <label htmlFor="listing-category">Categorie</label>
          <select id="listing-category" name="categoryId" value={categoryId} onChange={(event) => {
            setCategoryId(event.target.value);
            const previous = Number(event.target.value) === existing?.categoryId ? existing.attributes : undefined;
            setManual({ ...previous, title: manual.title });
            setMetadata({});
            setFailure(null);
          }} required>
            <option value="">Alege categoria</option>
            {items.map(({ id, name }) => <option key={id} value={id}>{name}</option>)}
          </select>
        </div>
        {!existing && <div className="field">
          <label htmlFor="listing-type">Tipul vânzării</label>
          <select id="listing-type" value={listingType} onChange={(event) => setListingType(event.target.value)}>
            <option value="FIXED_PRICE">Preț fix</option>
            <option value="AUCTION">Licitație</option>
          </select>
        </div>}
        {isBook && <BookLookup initialIsbn={original?.isbn} onResult={applyBookDetails} />}
        <Field label="Titlu" name="title" maxLength={200} required {...editable('title')} />
        <div className="field">
          <label htmlFor="listing-description">Descriere</label>
          <textarea id="listing-description" name="description" rows={5} maxLength={10000} required defaultValue={existing?.description} />
        </div>
        <Field label={`Preț (${currency})`} name="price" type="number" min="0.01" max="999999999999.99" step="0.01"
          required={listingType === 'FIXED_PRICE'} hidden={listingType === 'AUCTION'} value={price}
          onChange={event => setPrice(event.target.value)} />
        {listingType === 'AUCTION' && <fieldset className="auction-terms">
          <legend>Condiții licitație</legend>
          <Field label="Începe la" name="startsAt" type="datetime-local" required
            defaultValue={new Date(Date.now() + 5 * 60_000 - new Date().getTimezoneOffset() * 60_000).toISOString().slice(0, 16)} />
          <Field label="Se încheie la" name="endsAt" type="datetime-local" required
            defaultValue={new Date(Date.now() + 24 * 60 * 60_000 - new Date().getTimezoneOffset() * 60_000).toISOString().slice(0, 16)} />
          <Field label={`Oferta de pornire (${currency})`} name="startingPrice" type="number" min="0.01" max="999999999999.99" step="0.01" required defaultValue="1" />
          <Field label={`Preț de rezervă (${currency}, opțional)`} name="reservePrice" type="number" min="0.01" max="999999999999.99" step="0.01" />
          <Field label={`Pas minim (${currency})`} name="minimumIncrement" type="number" min="0.01" max="999999999999.99" step="0.01" required defaultValue="1" />
        </fieldset>}
        {categoryId && <Resource result={category}>{({ attributes, suggestions }) => attributes.length > 0 && <fieldset key={categoryId}>
          <legend>Detalii pentru categoria aleasă</legend>
          {isPart && <PcPartLookup category={category.data}
            onSelect={specs => setManual(current => ({ ...current, ...specs }))} />}
          {attributes.map((definition) => {
            const { code, required } = definition;
            if (isBook && code === 'isbn') return null;
            if (isBook && Object.hasOwn(bookFields, code)) {
              const { label, max } = bookFields[code];
              return <Field key={code} label={label} name={`attributes.${code}`} required={required}
                {...(max ? { type: 'number', min: 1, step: 1, max } : { maxLength: 1000 })} {...editable(code)} />;
            }
            return <AttributeField key={code} definition={definition}
              control={isPart ? editable(code) : undefined}
              suggestions={suggestions?.[code]} value={original?.[code]} />;
          })}
        </fieldset>}</Resource>}
        {isPart && (draft
          ? <PcPartValuation key={JSON.stringify(draft)} draft={draft}
              askingPrice={listingType === 'FIXED_PRICE' ? Number(price) : null}
              onUseMedian={listingType === 'FIXED_PRICE' ? setPrice : undefined} />
          : <p>Completează specificațiile și starea pentru a estima prețul înainte de publicare.</p>)}
        <ListingPhotos photos={photos} onChange={(next) => { setPhotos(next); setPhotosChanged(true); }} />
        {failure && <div className="notice error" role="alert">
          <div>{failure.message}
            {failure.fields?.length > 0 && <ul>{failure.fields.map(({ field, message }, index) =>
              <li key={index}>{category.data?.attributes.find(({ code }) => field === `attributes.${code}`)?.name ?? field}: {message}</li>)}</ul>}
          </div>
        </div>}
        <button className="primary-button" type="submit" disabled={!categoryId || !category.data || busy}>
          {existing ? (busy ? 'Se salvează…' : 'Salvează modificările') : (busy ? 'Se publică…' : 'Publică anunțul')}
        </button>
      </fieldset>
    </form> : <p>Nu există categorii disponibile momentan.</p>}</Resource>
  </section>;
}

const emptyCategory = async () => null;
