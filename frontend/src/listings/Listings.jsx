import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import Field from '../components/Field.jsx';
import { useAuth } from '../auth/AuthContext.jsx';
import { describeError, listingsApi } from '../auth/api.js';
import ListingPhotos from './ListingPhotos.jsx';
import ListingGallery from './ListingGallery.jsx';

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

function formatPrice({ price, currency }) {
  if (price == null) return 'Preț nespecificat';
  return new Intl.NumberFormat('ro-RO', { style: 'currency', currency }).format(price);
}

export function ListingCatalog({ mine = false }) {
  const [page, setPage] = useState(0);
  const [filters, setFilters] = useState({});
  const [filterError, setFilterError] = useState('');
  const [pendingDelete, setPendingDelete] = useState(null);
  const [failure, setFailure] = useState('');
  const [busy, setBusy] = useState(false);
  const categories = useResource(mine ? emptyCategory : loadCategories);
  const query = new URLSearchParams({ ...filters, limit: PAGE_SIZE + 1, offset: page * PAGE_SIZE });
  const listings = useResource(mine ? loadMine : loadCatalog, `?${query}`);
  const heading = mine ? 'Anunțurile mele' : 'Anunțuri';
  useEffect(() => { document.title = `${heading} · Piața`; }, [heading]);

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
      <div><h1>{heading}</h1><p>{mine ? 'Editează sau șterge anunțurile publicate de tine.' : 'Cele mai noi anunțuri din Piața.'}</p></div>
      <Link className="primary-button" to="/anunturi/nou">Publică un anunț</Link>
    </div>
    {!mine && <form className="market-panel catalog-filter" onSubmit={applyFilters} onReset={() => {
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
      {items.length ? <ul className="listing-grid">
      {items.slice(0, PAGE_SIZE).map((listing) => <li key={listing.id} className="market-panel">
        <Link className="listing-card-link" to={`/anunturi/${listing.id}`}>
          {listing.imageUrls?.[0] && <img className="listing-cover" src={listing.imageUrls[0]} alt="" loading="lazy" />}
          <h2 className="market-link">{listing.title}</h2>
        </Link>
        <p className="listing-preview">{listing.description}</p>
        <strong>{formatPrice(listing)}</strong>
        {mine && <div className="listing-actions">
          <Link className="primary-button" to={`/anunturi/${listing.id}/editeaza`}>Editează</Link>
          <button className="danger-button" type="button" disabled={busy} onClick={() => {
            setFailure('');
            setPendingDelete(listing);
          }}>Șterge</button>
        </div>}
        {pendingDelete?.id === listing.id && <div className="delete-confirm">
          <p>Ștergi definitiv „{listing.title}” și pozele lui?</p>
          {failure && <p role="alert">{failure}</p>}
          <div className="listing-actions">
            <button className="danger-button" type="button" disabled={busy} onClick={remove}>Confirmă ștergerea</button>
            <button className="market-link" type="button" disabled={busy} onClick={() => setPendingDelete(null)}>Anulează</button>
          </div>
        </div>}
      </li>)}
      </ul> : <p className="market-panel">Nu sunt anunțuri de afișat aici.</p>}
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
  useEffect(() => { document.title = listing.data ? `${listing.data.title} · Piața` : 'Detalii anunț · Piața'; }, [listing.data]);

  return <>
    <Link className="market-link" to="/anunturi">← Toate anunțurile</Link>
    <Resource result={listing}>{(item) => <article className="market-panel listing-detail">
      <h1>{item.title}</h1>
      <p><strong>{formatPrice(item)}</strong> · {item.listingType === 'AUCTION' ? 'Licitație' : 'Preț fix'}</p>
      {item.imageUrls?.length > 0 && <ListingGallery key={item.id} title={item.title} images={item.imageUrls} />}
      <p className="listing-description">{item.description}</p>
      <ListingAttributes listing={item} />
    </article>}</Resource>
  </>;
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
  </>;
}

function AttributeField({ definition, value }) {
  const { name, code, required, dataType } = definition;
  if (dataType === 'BOOLEAN') return <div className="field">
    <label htmlFor={`attribute-${code}`}>{name}</label>
    <select id={`attribute-${code}`} name={`attributes.${code}`} required={required} defaultValue={String(value ?? '')}>
      <option value="">{required ? 'Alege o opțiune' : 'Nespecificat'}</option>
      <option value="true">Da</option>
      <option value="false">Nu</option>
    </select>
  </div>;
  return <Field label={name} name={`attributes.${code}`} required={required} defaultValue={value ?? ''}
    type={dataType === 'NUMBER' ? 'number' : 'text'} step={dataType === 'NUMBER' ? 'any' : undefined}
    maxLength={dataType === 'TEXT' ? 1000 : undefined} />;
}

export function EditListing() {
  const { id } = useParams();
  const { user } = useAuth();
  const listing = useResource(listingsApi.find, id);
  return <Resource result={listing}>{(item) => item.sellerId === user.id
    ? <ListingForm key={id} existing={item} />
    : <p role="alert">Poți edita doar anunțurile tale.</p>}</Resource>;
}

export function ListingForm({ existing }) {
  const navigate = useNavigate();
  const { refresh } = useAuth();
  const categories = useResource(loadCategories);
  const [categoryId, setCategoryId] = useState(existing ? String(existing.categoryId) : '');
  const category = useResource(categoryId ? listingsApi.category : emptyCategory, categoryId);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const [photos, setPhotos] = useState(() => (existing?.imageUrls ?? []).map((url, index) => ({
    id: url, url, name: `Poza ${index + 1}`, position: Number(url.split('/').at(-1)),
  })));
  const [photosChanged, setPhotosChanged] = useState(false);
  const heading = existing ? 'Editează anunțul' : 'Publică un anunț';
  const currency = existing?.currency ?? 'RON';
  const listingType = existing?.listingType ?? 'FIXED_PRICE';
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
        price: fields.get('price') === '' ? null : Number(fields.get('price')), currency, attributes,
      };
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
            setFailure(null);
          }} required>
            <option value="">Alege categoria</option>
            {items.map(({ id, name }) => <option key={id} value={id}>{name}</option>)}
          </select>
        </div>
        <Field label="Titlu" name="title" maxLength={200} required defaultValue={existing?.title} />
        <div className="field">
          <label htmlFor="listing-description">Descriere</label>
          <textarea id="listing-description" name="description" rows={5} maxLength={10000} required defaultValue={existing?.description} />
        </div>
        <Field label={`Preț (${currency})`} name="price" type="number" min="0.01" max="999999999999.99" step="0.01"
          required={listingType === 'FIXED_PRICE'} defaultValue={existing?.price ?? ''} />
        {categoryId && <Resource result={category}>{({ attributes }) => attributes.length > 0 && <fieldset key={categoryId}>
          <legend>Detalii pentru categoria aleasă</legend>
          {attributes.map((definition) => <AttributeField key={definition.code} definition={definition}
            value={Number(categoryId) === existing?.categoryId ? existing.attributes?.[definition.code] : undefined} />)}
        </fieldset>}</Resource>}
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
