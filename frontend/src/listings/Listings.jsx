import { useEffect, useId, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import Field from '../components/Field.jsx';
import { useAuth } from '../auth/AuthContext.jsx';
import { activityApi, describeError, listingsApi } from '../auth/api.js';
import AuctionPanel from './AuctionPanel.jsx';
import { Contact, Sell, LocalEstimate } from '../Trading.jsx';
import SpecificationFilters, { conditionOptions, validateRanges } from './SpecificationFilters.jsx';
import CategoryPicker, { isGroup } from './CategoryPicker.jsx';
import { FavoriteButton, useFavoriteIds } from './Favorites.jsx';
import ListingPhotos from './ListingPhotos.jsx';
import BookLookup, { bookFields } from './BookLookup.jsx';
import PcPartLookup from './PcPartLookup.jsx';
import ListingGallery from './ListingGallery.jsx';
import ListingValuation, { ComparableValuation, DeviceReference, PcPartValuation } from './ListingValuation.jsx';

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
  if (result.error?.status === 400 && result.error.errors?.length) {
    return <p role="alert" className="notice error">{result.error.errors[0].message}</p>;
  }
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

export function ListingCatalog({ mine = false, favorites = false, history = false }) {
  const catalog = !mine && !favorites && !history;
  const [search, setSearch] = useSearchParams();
  const initialQuery = catalog ? search.get('q')?.trim().slice(0, 200) || '' : '';
  const initialCategory = catalog && /^[1-9]\d*$/.test(search.get('categoryId')) ? search.get('categoryId') : '';
  const [page, setPage] = useState(0);
  const [filters, setFilters] = useState(() => ({
    ...(initialQuery && { q: initialQuery }), ...(initialCategory && { categoryId: initialCategory }),
  }));
  const [filterError, setFilterError] = useState('');
  const [pendingDelete, setPendingDelete] = useState(null);
  const [failure, setFailure] = useState('');
  const [busy, setBusy] = useState(false);
  const [confirmClear, setConfirmClear] = useState(false);
  const [categoryId, setCategoryId] = useState(initialCategory);
  const categories = useResource(catalog ? loadCategories : emptyCategory);
  const category = useResource(categoryId ? listingsApi.category : emptyCategory, categoryId);
  const query = new URLSearchParams({ ...filters, limit: PAGE_SIZE + 1, offset: page * PAGE_SIZE });
  const load = history ? activityApi.history : favorites ? activityApi.favorites : mine ? loadMine : loadCatalog;
  const listings = useResource(load, `?${query}`);
  const marks = useFavoriteIds(!favorites && listings.data ? listings.data.slice(0, PAGE_SIZE).map((row) => row.id) : []);
  const heading = history ? 'Istoric vizualizări' : favorites ? 'Favorite' : mine ? 'Anunțurile mele' : 'Anunțuri';
  useEffect(() => { document.title = `${heading} · Piața`; }, [heading]);

  function updateFavorite(id, save) {
    if (!favorites) return marks.update(id, save);
    if (page > 0 && listings.data.length === 1) setPage(page - 1);
    else listings.retry();
  }

  function applyFilters(event) {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    const invalid = validateRanges(values, category.data);
    if (invalid) {
      setFilterError(invalid);
      return;
    }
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

  async function forget(id) {
    setBusy(true);
    setFailure('');
    try {
      await activityApi.forget(id);
      setConfirmClear(false);
      if (id == null) setPage(0);
      else if (page > 0 && listings.data.length === 1) setPage(page - 1);
      listings.retry();
    } catch { setFailure('Nu am putut actualiza istoricul. Încearcă din nou.'); }
    finally { setBusy(false); }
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
      <div><h1>{heading}</h1><p>{history ? 'Ultimele 100 de anunțuri deschise din contul tău. Doar tu vezi această listă.'
        : favorites ? 'Anunțurile salvate de tine, începând cu cele mai recente.'
        : mine ? 'Editează sau șterge anunțurile publicate de tine.' : 'Cele mai noi anunțuri din Piața.'}</p></div>
      {history ? listings.data?.length > 0 && <button className="danger-button" disabled={busy}
        onClick={() => setConfirmClear(true)}>Șterge istoricul</button>
        : <Link className="primary-button" to="/anunturi/nou">Publică un anunț</Link>}
    </div>
    {history && confirmClear && <div className="market-panel history-confirm">
      Ștergi toate vizualizările din acest cont? Anunțurile și favoritele rămân salvate.
      <div className="listing-actions">
        <button className="danger-button" disabled={busy} onClick={() => forget()}>Confirmă ștergerea</button>
        <button className="market-link" disabled={busy} onClick={() => setConfirmClear(false)}>Anulează</button>
      </div>
    </div>}
    {history && failure && <p role="alert" className="notice error">{failure}</p>}
    {catalog && <form className="market-panel catalog-filter" onSubmit={applyFilters} onReset={() => {
      if (search.size) setSearch({}, { replace: true });
      setFilters({});
      setCategoryId('');
      setFilterError('');
      setPage(0);
    }}>
      <Field label="Caută după titlu" defaultValue={initialQuery} name="q" type="search" maxLength={200} placeholder="De exemplu, laptop" />
      <CategoryPicker items={categories.data} value={categoryId} onChange={id => { setCategoryId(id); setFilterError(''); }} />
      {categories.error && <button className="market-link" type="button" onClick={categories.retry}>Reîncarcă categoriile</button>}
      <Field label="Preț minim (RON)" name="minPrice" type="number" min="0" max="999999999999.99" step="0.01" />
      <Field label="Preț maxim (RON)" name="maxPrice" type="number" min="0" max="999999999999.99" step="0.01" />
      <div className="field">
        <label htmlFor="catalog-sort">Sortează după</label>
        <select id="catalog-sort" name="sort">
          <option value="NEWEST">Cele mai noi</option>
          <option value="OLDEST">Cele mai vechi</option>
          <option value="PRICE_ASC">Preț crescător (RON)</option>
          <option value="PRICE_DESC">Preț descrescător (RON)</option>
        </select>
      </div>
      {categoryId && <Resource result={category}>{(data) => <SpecificationFilters key={categoryId} category={data} />}</Resource>}
      {filterError && <p role="alert" className="notice error">{filterError}</p>}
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
        {history && <button className="market-link history-remove" disabled={busy}
          onClick={() => forget(listing.id)}>Elimină din istoric</button>}
        {listing.status === 'SOLD' && <p className="sold-label">Vândut</p>}
        {listing.status === 'CLOSED' && <p>Anunț închis</p>}
        {mine && listing.listingType !== 'AUCTION' && listing.status !== 'SOLD' && <>
        <Sell listing={listing} onDone={listings.retry} />
        <div className="listing-actions">
          <Link className="primary-button" to={`/anunturi/${listing.id}/editeaza`}>Editează</Link>
          <button className="danger-button" type="button" disabled={busy} onClick={() => {
            setFailure('');
            setPendingDelete(listing);
          }}>Șterge</button>
        </div></>}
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
      </ul> : history ? <p className="market-panel">Istoricul este gol. <Link className="market-link" to="/anunturi">Descoperă anunțuri</Link></p>
        : favorites ? <p className="market-panel">Nu ai salvat încă niciun anunț. <Link className="market-link" to="/anunturi">Vezi anunțurile</Link></p>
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
  const { user } = useAuth();
  const viewedId = listing.data?.id;
  const [historyFailed, setHistoryFailed] = useState(false);
  useEffect(() => {
    setHistoryFailed(false);
    if (!user || !viewedId) return;
    let active = true;
    activityApi.remember(viewedId).catch(() => { if (active) setHistoryFailed(true); });
    return () => { active = false; };
  }, [user?.id, viewedId]);
  const marks = useFavoriteIds(listing.data ? [listing.data.id] : []);
  useEffect(() => { document.title = listing.data ? `${listing.data.title} · Piața` : 'Detalii anunț · Piața'; }, [listing.data]);

  return <>
    <Link className="market-link" to="/anunturi">← Toate anunțurile</Link>
    {historyFailed && <p role="status">Vizualizarea nu a putut fi salvată în istoric.</p>}
    <Resource result={listing}>{(item) => <article className="market-panel listing-detail">
      <h1>{item.title}</h1>
      <Link className="market-link" to={`/vanzatori/${item.sellerId}`}>Profilul vânzătorului</Link>
      {item.listingType === 'FIXED_PRICE' && item.status === 'SOLD' && <p className="sold-label">Vândut</p>}
      {item.listingType === 'FIXED_PRICE' && item.status === 'ACTIVE' && user?.id === item.sellerId &&
        <Sell listing={item} onDone={listing.retry} />}
      {item.listingType === 'FIXED_PRICE' && item.status === 'ACTIVE' && user?.id !== item.sellerId &&
        <Contact listingId={item.id} />}
      {marks.failed && <button className="market-link" type="button" onClick={marks.retry}>Reîncarcă favoritele</button>}
      {marks.saved && <FavoriteButton key={`favorite-${item.id}`} listing={item} saved={marks.saved.includes(item.id)} onChange={marks.update} />}
      <p><strong>{formatPrice(item)}</strong> · {item.listingType === 'AUCTION' ? 'Licitație' : 'Preț fix'}</p>
      {item.imageUrls?.length > 0 && <ListingGallery key={`gallery-${item.id}`} title={item.title} images={item.imageUrls} />}
      <p className="listing-description">{item.description}</p>
      {item.listingType === 'AUCTION' && <AuctionPanel key={item.id} listing={item} />}
      <ListingAttributes listing={item} />
      {user && item.status === 'ACTIVE' && item.listingType === 'FIXED_PRICE' && <LocalEstimate listing={item} />}
    </article>}</Resource>
    {viewedId && <Recommendations key={viewedId} id={viewedId} />}
  </>;
}

function Recommendations({ id }) {
  const result = useResource(listingsApi.similar, id);
  if (!result.data?.length && !result.error) return null;
  return <section className="recommendations" aria-labelledby="related-title">
    <h2 id="related-title">Anunțuri similare</h2>
    {result.error ? <button className="market-link" onClick={result.retry}>Reîncarcă recomandările</button>
      : <ul className="listing-grid">{result.data.map(({ listing, matchingAttributes }) => {
        const shared = matchingAttributes.slice(0, 2).map((code) => listing.attributes[code]).join(' · ');
        return <li key={listing.id} className="market-panel">
          <Link className="listing-card-link" to={`/anunturi/${listing.id}`}>
            {listing.imageUrls?.[0] && <img className="listing-cover" src={listing.imageUrls[0]} alt="" loading="lazy" />}
            <h3 className="market-link">{listing.title}</h3>
          </Link>
          <p>{shared ? 'În comun · ' + shared : 'Titlu similar'}</p>
          <strong>{formatPrice(listing)}</strong>
        </li>;
      })}</ul>}
  </section>;
}

function ListingAttributes({ listing }) {
  const category = useResource(listingsApi.category, listing.categoryId);
  const values = Object.entries(listing.attributes ?? {}).filter(([, value]) => value != null);
  const names = new Map(category.data?.attributes.map(({ code, name }) => [code, name]));

  return <>
    {category.data && <p>Categorie: <Link className="market-link" to={'/anunturi?categoryId=' + listing.categoryId}>
      {category.data.name}</Link></p>}
    {values.length > 0 && <dl className="account-details">
      {values.map(([code, value]) => <div key={code}>
        <dt>{names.get(code) ?? code}</dt>
        <dd>{typeof value === 'boolean' ? (value ? 'Da' : 'Nu') : String(value)}</dd>
      </div>)}
    </dl>}
    {category.data?.slug === 'electronics' && <ListingValuation key={listing.id} listing={listing} />}
    <DeviceReference key={'device-' + listing.id} slug={category.data?.slug} attributes={listing.attributes} />
    {category.data?.attributes.some(({ code }) => code === 'part_condition') &&
      <PcPartValuation key={listing.id} listing={listing} />}
    {category.data?.slug === 'books' && <ComparableValuation key={listing.id} listing={listing} book />}
    {category.data?.slug === 'game-consoles' && <ComparableValuation key={listing.id} listing={listing} />}
  </>;
}

const partLimits = {
  age_months: [0, 600, 1], rpm: [1, 20000, 1],
  screen_inches: [1, 200, 'any'], width_px: [1, 32768, 1], height_px: [1, 32768, 1],
  refresh_hz: [1, 2000, 1], modules: [1, 64, 1], module_gb: [1, 2048, 1], speed_mts: [1, 50000, 1],
  core_count: [1, 512, 1], base_clock_ghz: [0.1, 15, 'any'], tdp_w: [1, 1000, 1],
  memory_slots: [1, 64, 1], max_memory_gb: [1, 65536, 1], capacity_gb: [1, 262144, 1],
};

function productLimits(code) {
  switch (code) {
    case 'age_months': case 'warranty_months': return [0, 600, 1];
    case 'battery_health': return [0, 100, 1];
    case 'days_used': return [0, 36525, 1];
    case 'year': return [1000, new Date().getFullYear() + 1, 1];
    case 'screen_inches': case 'screen_size_cm': return [0.000001, 500, 'any'];
    case 'ram_gb': case 'storage_gb': return [0.000001, 1048576, 'any'];
    case 'rear_camera_mp': case 'front_camera_mp': return [0, 10000000, 'any'];
    case 'shutter_count': case 'fan_count': return [0, 10000000, 1];
    case 'battery_mah': case 'string_count': case 'key_count': case 'piece_count':
    case 'dpi': case 'rpm': return [1, 10000000, 1];
    default: return [0.000001, 10000000, 'any'];
  }
}

function AttributeField({ definition, value, suggestions, input, part, product }) {
  const { name, code, required, dataType } = definition;
  if (code === 'part_model') return <Field label={name} name="attributes.part_model" required={required}
    {...input} maxLength={100} hint="Scrie modelul fără marcă pentru comparația cu anunțurile locale." />;
  if (suggestions?.length && dataType === 'TEXT' && !conditionOptions[code]) return <>
    <Field label={name} name={`attributes.${code}`} list={`suggestions-${code}`} required={required}
      {...input} maxLength={100}
      hint={part && code !== 'brand' ? 'Alege o sugestie pentru estimarea AI sau introdu altă valoare.' : undefined} />
    <datalist id={`suggestions-${code}`}>{suggestions.map(label => <option key={label} value={label} />)}</datalist>
  </>;
  if (dataType === 'NUMBER' && (product || (part && Object.hasOwn(partLimits, code)))) {
    const [min, max, step] = product ? productLimits(code) : partLimits[code];
    return <Field label={name} name={`attributes.${code}`} type="number" min={min} max={max} step={step}
      required={required} {...input}
      hint={part && code === 'age_months' ? 'Opțional. Comparăm ofertele cu o vechime apropiată (±6 luni).'
        : code === 'capacity_gb' ? 'Pentru 1 TB, introdu 1000 GB.' : undefined} />;
  }
  const options = code === 'console_model' ? ['PS5 Disc','PS5 Digital','PS5 Slim Disc','PS5 Slim Digital',
    'Xbox Series X 1TB','Xbox Series S 512GB','Nintendo Switch Lite Gray','Nintendo Switch OLED White']
    : conditionOptions[code];
  if (options) return <div className="field"><label htmlFor={code}>{name}</label>
    <select id={code} name={`attributes.${code}`} required={required} {...input}>
      <option value="">Alege</option>{[...new Set([...options, ...(value ? [value] : [])])].map(v => <option key={v}>{v}</option>)}
    </select></div>;
  if (code === 'controller_count') return <Field label={name} name={`attributes.${code}`} type="number"
    min="0" max="16" step="1" required {...input} />;
  if (dataType === 'BOOLEAN') return <div className="field">
    <label htmlFor={`attribute-${code}`}>{name}</label>
    <select id={`attribute-${code}`} name={`attributes.${code}`} required={required} {...input}>
      <option value="">{required ? 'Alege o opțiune' : 'Nespecificat'}</option>
      <option value="true">Da</option>
      <option value="false">Nu</option>
    </select>
  </div>;
  return <Field label={name} name={`attributes.${code}`} required={required} {...input}
    type={dataType === 'NUMBER' ? 'number' : 'text'} step={dataType === 'NUMBER' ? 'any' : undefined}
    maxLength={dataType === 'TEXT' ? (part ? 100 : product ? 150 : 1000) : undefined} />;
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

function valuationDraft(category, values, currency, listingId, isbnOnly = false) {
  const attributes = {};
  for (const { code, required, dataType } of category.attributes) {
    if (isbnOnly && code !== 'isbn' && code !== 'book_condition') continue;
    const raw = String(values[code] ?? (code === 'controller_count' ? 1 : '')).trim();
    if (!raw && (required || isbnOnly)) return null;
    if (raw) attributes[code] = dataType === 'NUMBER' ? Number(raw) : dataType === 'BOOLEAN' ? raw === 'true' : raw;
  }
  return { categoryId: category.id, currency, listingId, attributes };
}

export function ListingForm({ existing }) {
  const formId = useId();
  const navigate = useNavigate();
  const { refresh } = useAuth();
  const categories = useResource(loadCategories);
  const [categoryId, setCategoryId] = useState(existing ? String(existing.categoryId) : '');
  const [listingType, setListingType] = useState(existing?.listingType ?? 'FIXED_PRICE');
  const leaf = categoryId && !isGroup(categories.data, categoryId);
  const category = useResource(leaf ? listingsApi.category : emptyCategory, categoryId);
  const isBook = category.data?.slug === 'books' && category.data.attributes.some(({ code }) => code === 'isbn');
  const isConsole = category.data?.slug === 'game-consoles';
  const isElectronics = category.data?.slug === 'electronics';
  const [manual, setManual] = useState({ ...existing?.attributes, title: existing?.title });
  const [metadata, setMetadata] = useState({});
  const original = Number(categoryId) === existing?.categoryId ? existing.attributes : undefined;

  function editable(code) {
    return {
      value: manual[code] ?? metadata[code] ?? (code === 'controller_count' ? 1 : ''),
      onChange: (event) => {
        const value = event.target.value;
        setManual((current) => ({ ...current, [code]: value }));
      },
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
  const isProduct = category.data?.attributes.some(({ code }) => code === 'item_condition');
  const draft = category.data && valuationDraft(category.data, { ...metadata, ...manual }, currency, existing?.id);
  const comparable = isBook ? valuationDraft(category.data, manual, currency, existing?.id, true) : draft;
  const title = (manual.title ?? metadata.title ?? '').trim();
  useEffect(() => { document.title = `${heading} · Piața`; }, [heading]);

  async function submit(event) {
    event.preventDefault();
    if (busy || !leaf || !category.data) return;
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
    <Resource result={categories}>{(items) => items.length ? <>
    <form id={formId} onSubmit={submit} aria-busy={busy}>
      <fieldset disabled={busy}>
        <div className="listing-fields">
          <CategoryPicker items={items} value={categoryId} required onChange={id => {
            setCategoryId(id);
            const previous = Number(id) === existing?.categoryId ? existing.attributes : undefined;
            setManual({ ...previous, title: manual.title });
            setMetadata({});
            setFailure(null);
          }} />
        </div>
        {!existing && <div className="field">
          <label htmlFor="listing-type">Tipul vânzării</label>
          <select id="listing-type" value={listingType} onChange={(event) => setListingType(event.target.value)}>
            <option value="FIXED_PRICE">Preț fix</option>
            <option value="AUCTION">Licitație</option>
          </select>
        </div>}
        {isBook && <BookLookup isbn={manual.isbn ?? ''} onChange={editable('isbn').onChange} onResult={applyBookDetails} />}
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
        {leaf && <Resource result={category}>{({ attributes, suggestions }) => attributes.length > 0 && <fieldset key={categoryId}>
          <legend>Detalii pentru categoria aleasă</legend>
          {isPart && <PcPartLookup category={category.data}
            onSelect={specs => setManual(current => ({ ...current, ...specs }))} />}
          <div className="listing-fields">{attributes.map((definition) => {
            const { code, required } = definition;
            if (isBook && code === 'isbn') return null;
            if (isBook && Object.hasOwn(bookFields, code)) {
              const { label, max } = bookFields[code];
              return <Field key={code} label={label} name={`attributes.${code}`} required={required}
                {...(max ? { type: 'number', min: 1, step: 1, max } : { maxLength: 1000 })} {...editable(code)} />;
            }
            return <AttributeField key={code} definition={definition}
              input={editable(code)} part={isPart} product={isProduct}
              suggestions={suggestions?.[code]} value={original?.[code]} />;
          })}</div>
        </fieldset>}</Resource>}
        {draft && title && <LocalEstimate preview={{ draft, listingType, title }}
          askingPrice={listingType === 'FIXED_PRICE' ? price : undefined}
          onUsePrice={listingType === 'FIXED_PRICE' ? setPrice : undefined} />}
        {isPart && (draft
          ? <PcPartValuation key={JSON.stringify(draft)} draft={draft}
              askingPrice={listingType === 'FIXED_PRICE' ? Number(price) : null}
              onUseMedian={listingType === 'FIXED_PRICE' ? setPrice : undefined} />
          : <p>Completează specificațiile și starea pentru a estima prețul înainte de publicare.</p>)}
        {(isBook || isConsole) && (comparable
          ? <ComparableValuation key={JSON.stringify(comparable)} book={isBook} draft={comparable}
              onUsePrice={listingType === 'FIXED_PRICE' ? setPrice : undefined} />
          : <p>{isBook ? 'Completează ISBN-ul și starea cărții pentru a estima prețul.'
            : 'Completează detaliile consolei pentru a estima prețul.'}</p>)}
        {draft && <DeviceReference key={'device-' + JSON.stringify(draft)} slug={category.data.slug} attributes={draft.attributes} draft />}
        <ListingPhotos photos={photos} onChange={(next) => { setPhotos(next); setPhotosChanged(true); }} />
        {failure && <div className="notice error" role="alert">
          <div>{failure.message}
            {failure.fields?.length > 0 && <ul>{failure.fields.map(({ field, message }, index) =>
              <li key={index}>{category.data?.attributes.find(({ code }) => field === `attributes.${code}`)?.name ?? field}: {message}</li>)}</ul>}
          </div>
        </div>}
      </fieldset>
    </form>
    {isElectronics && <ListingValuation draft={{ brand: editable('brand'), year: editable('year') }} />}
    <button className="primary-button" form={formId} type="submit" disabled={!leaf || !category.data || busy}>
      {existing ? (busy ? 'Se salvează…' : 'Salvează modificările') : (busy ? 'Se publică…' : 'Publică anunțul')}
    </button>
    </> : <p>Nu există categorii disponibile momentan.</p>}</Resource>
  </section>;
}

const emptyCategory = async () => null;
