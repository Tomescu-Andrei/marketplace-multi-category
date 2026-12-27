import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext.jsx';
import { describeError, listingsApi } from '../auth/api.js';

const numericFields = {
  handheld: [
    ['ramGb', 'RAM (GB)'], ['storageGb', 'Stocare (GB)'], ['releaseYear', 'Anul lansării'],
    ['daysUsed', 'Zile de utilizare'], ['batteryMah', 'Baterie (mAh)'],
    ['screenSizeCm', 'Diagonală (cm)'], ['rearCameraMp', 'Cameră principală (MP)'],
    ['frontCameraMp', 'Cameră frontală (MP)'], ['weightGrams', 'Greutate (g)'],
  ],
  laptop: [['ramGb', 'RAM (GB)'], ['storageGb', 'Stocare (GB)'], ['screenInches', 'Diagonală (inch)']],
};

function numericLimits(name, phone) {
  if (name === 'releaseYear') return { min: 1900, max: 9999, step: 1 };
  if (name === 'daysUsed') return { min: 0, step: 1 };
  if (name === 'batteryMah' || (!phone && name !== 'screenInches')) return { min: 1, step: 1 };
  if (name === 'screenInches') return { min: 0.001, max: 99.999, step: 0.001 };
  return { min: name.endsWith('CameraMp') ? 0 : 0.000001, step: 0.000001 };
}

function priceIn(amount, currency) {
  return new Intl.NumberFormat('ro-RO', { style: 'currency', currency, currencyDisplay: 'code' }).format(amount);
}

function deviceResult(phone, estimate) {
  const value = phone ? estimate.normalizedUsedPrice : estimate.estimatedListedPrice;
  return phone ? `Scor estimat pe scala normalizată a setului de date: ${value.toLocaleString('ro-RO')}. Scorul nu reprezintă un preț în lei.`
    : `Preț estimat pe scala ofertelor PCComponentes: ${value.toLocaleString('ro-RO')}. Moneda sursei este neconfirmată.`;
}

// Keep the training-scale prediction separate from the local RON price recommendation.
export function DeviceReference({ slug, attributes = {}, draft }) {
  const { user } = useAuth();
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const phone = slug === 'smartphones' || slug === 'tablets';
  if (!user || (!phone && slug !== 'laptops')) return null;
  const a = attributes;
  const memory = { ramGb: a.ram_gb, storageGb: a.storage_gb };
  const payload = phone ? {
    ...memory, deviceBrand: a.brand?.toLowerCase() === 'samsung' ? 'Samsung' : a.brand,
    os: a.os, supports4g: a.supports_4g, supports5g: a.supports_5g, batteryMah: a.battery_mah,
    screenSizeCm: a.screen_size_cm, rearCameraMp: a.rear_camera_mp, frontCameraMp: a.front_camera_mp,
    weightGrams: a.weight_grams, releaseYear: a.year, daysUsed: a.days_used,
  } : {
    ...memory, brand: a.brand, model: a.model, cpu: a.cpu, gpu: a.gpu, storageType: a.storage_type,
    screenInches: a.screen_inches, touchscreen: a.touchscreen,
  };
  const ready = phone ? a.os && a.supports_4g != null && a.supports_5g != null
    : a.cpu && a.ram_gb && a.storage_gb && a.screen_inches && a.touchscreen != null;

  async function estimate() {
    setBusy(true);
    setMessage('');
    try {
      const result = await (phone ? listingsApi.estimateHandheld(payload) : listingsApi.estimateLaptop(payload));
      setMessage(deviceResult(phone, result));
    } catch (error) {
      setMessage(error.errors?.[0]?.message || describeError(error));
    } finally { setBusy(false); }
  }

  if (!ready && !draft) return null;
  return <details className="listing-valuation">
    <summary>{phone ? 'Scor AI pentru dispozitiv' : 'Reper AI pentru laptopuri recondiționate'}</summary>
    {!ready ? <p>{phone ? 'Completează sistemul de operare și suportul 4G și 5G pentru a calcula scorul.'
      : 'Completează procesorul, memoria RAM, stocarea, diagonala și opțiunea de ecran tactil pentru acest reper.'}</p>
      : <>
        <p>Acest model folosește specificațiile din anunț și oferă un reper pe scala datelor de cercetare.
          {phone && ' Pentru valorile numerice lipsă se folosesc medianele de antrenare.'}</p>
        <button type="button" disabled={busy} onClick={estimate}>{busy ? 'Se calculează…' : 'Calculează reperul AI'}</button>
        <p role="status">{message}</p>
      </>}
  </details>;
}

function PartPrices({ result, price, age }) {
  const { localLow, localHigh, localMedian, currency, comparableCount, catalogUsd, catalogRon } = result;
  const comparable = localLow != null && localHigh != null;
  const position = price < localLow ? 'sub' : price > localHigh ? 'peste' : 'în';
  return <>
    {localMedian == null
      ? <p>Oferte locale comparabile în {currency}: {comparableCount} din minimum 3.</p>
      : <p>Preț median cerut în {comparableCount} anunțuri cu aceeași configurație și stare: <strong>
        {priceIn(localMedian, currency)}</strong>.</p>}
    {age != null && <p>Comparația locală include o diferență de cel mult 6 luni față de vechimea declarată.</p>}
    {comparable && <p>Interval local orientativ: <strong>{priceIn(localLow, currency)} – {priceIn(localHigh, currency)}</strong>.
      {price > 0 && ` Prețul cerut este ${position} intervalul local.`}</p>}
    {result.otherCondition && <p>În starea „{result.otherCondition.condition}”, prețul median pentru aceeași configurație
      este {priceIn(result.otherCondition.median, currency)} ({result.otherCondition.comparableCount} oferte).</p>}
    {result.older && <p>La o vechime de {result.older.ageMonths} luni (±5 luni), în aceeași stare, prețul median
      este {priceIn(result.older.median, currency)} ({result.older.comparableCount} oferte).</p>}
    {catalogUsd == null
      ? <p>Modelul AI nu acoperă această configurație.</p>
      : <p>Reper AI de catalog (PCPartPicker, 2025): {catalogRon == null
        ? <strong>{priceIn(catalogUsd, 'USD')}</strong>
        : <><strong>{priceIn(catalogRon, 'RON')}</strong> ({priceIn(catalogUsd, 'USD')}, curs BCE din {result.exchangeRateDate.split('-').reverse().join('.')}).
          Interval istoric estimat: {priceIn(result.catalogLowRon, 'RON')} – {priceIn(result.catalogHighRon, 'RON')}</>}.
        Estimarea istorică nu ține cont de uzură sau vechime.</p>}
    {catalogUsd != null && result.factors?.length > 0 && <details className="price-factors">
      <summary>Cum s-a calculat reperul AI?</summary>
      {result.modelVersion === 'ram-xgb-v1' && <p>XGBoost compară memoria cu un kit Corsair DDR5 de 2 × 16 GB la 6000 MT/s.
        Contribuțiile Shapley iau în calcul toate combinațiile celor cinci specificații.</p>}
      <p>Modelul pornește de la {priceIn(result.baseUsd, 'USD')} și înmulțește această valoare
        cu factorii de mai jos. Valorile afișate sunt rotunjite.</p>
      <ul>{result.factors.map(({ code, label, value, multiplier }) =>
        <li key={code}><span>{label} · {value}</span>
          <strong>× {multiplier.toLocaleString('ro-RO', { minimumFractionDigits: 3, maximumFractionDigits: 3 })}</strong>
        </li>)}</ul>
      <p>Factorii reflectă asocieri din catalog. Prețurile locale sunt calculate separat.</p>
    </details>}
  </>;
}

export function PcPartValuation({ listing, draft, askingPrice, onUseMedian }) {
  const { user } = useAuth();
  const [result, setResult] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function estimate() {
    setBusy(true);
    setError('');
    setResult(null);
    try {
      setResult(draft ? await listingsApi.previewPcPart(draft) : await listingsApi.estimatePcPart(listing.id));
    } catch (failure) {
      setError(failure.errors?.[0]?.message || describeError(failure));
    } finally {
      setBusy(false);
    }
  }

  const content = <>
    {!user ? <Link to="/login">Autentifică-te pentru estimare</Link> : <>
      <button type="button" disabled={busy} onClick={estimate}>
        {busy ? 'Se calculează…' : draft ? 'Estimează înainte de publicare' : 'Calculează estimarea'}
      </button>
      {error && <p role="alert">{error}</p>}
      <div role="status">
        {result && <PartPrices result={result} age={(draft ?? listing).attributes?.age_months}
          price={draft ? askingPrice : listing.listingType === 'FIXED_PRICE' ? listing.price : null} />}
      </div>
      {result?.localMedian != null && onUseMedian && <button type="button"
        onClick={() => onUseMedian(String(result.localMedian))}>Folosește prețul median</button>}
    </>}
  </>;
  if (draft) return <section className="listing-valuation pc-preview">
    <h3>Catalog PC și anunțuri cu aceeași configurație</h3>{content}
  </section>;
  return <details className="listing-valuation">
    <summary>Estimare AI și prețuri locale</summary>
    {content}
  </details>;
}

export function ComparableValuation({ listing, book = false, draft, onUsePrice }) {
  const { user } = useAuth();
  const [message, setMessage] = useState('');
  const [localPrice, setLocalPrice] = useState(null);
  const [busy, setBusy] = useState(false);
  async function estimate() {
    setBusy(true);
    setLocalPrice(null);
    setMessage('');
    try {
      const result = draft
        ? await (book ? listingsApi.previewBook(draft) : listingsApi.previewConsole(draft))
        : await (book ? listingsApi.estimateBook(listing.id) : listingsApi.estimateConsole(listing.id));
      if (book && result.status === 'MISSING_ATTRIBUTES') {
        setMessage('Pentru estimare, anunțul trebuie să conțină ISBN-ul și starea cărții.');
      } else if (book && result.amount == null) {
        setMessage(`Oferte comparabile: ${result.comparableCount} din minimum 3 pentru aceeași ediție și monedă.`);
      } else if (result.amount == null) {
        setMessage('Sunt necesare cel puțin trei alte anunțuri comparabile pentru această consolă.');
      } else {
        const price = priceIn(result.amount, result.currency);
        if (result.currency === draft?.currency && (result.basis ?? result.status) === 'LOCAL_ASKING_PRICES') {
          setLocalPrice(result.amount);
        }
        setMessage(result.basis === 'US_LOOSE_GUIDE'
          ? `Reper PriceCharting (SUA, 7 decembrie 2026), model fără cutie: ${price}.`
          : `Estimare: ${price}, pe baza a ${result.comparableCount} anunțuri similare.`);
      }
    } catch (error) { setMessage(error.errors?.[0]?.message || describeError(error)); }
    finally { setBusy(false); }
  }
  const content = <>
    {user ? <button type="button" disabled={busy} onClick={estimate}>
      {busy ? 'Se calculează…' : draft ? 'Estimează înainte de publicare' : book ? 'Estimează cartea' : 'Estimează consola'}
    </button>
      : <Link to="/login">Autentifică-te pentru estimare</Link>}
    <p role="status">{message}</p>
    {localPrice != null && onUsePrice && <button type="button" onClick={() => onUsePrice(String(localPrice))}>
      Folosește prețul estimat
    </button>}
  </>;
  if (draft) return <section className="listing-valuation pc-preview">
    <h3>{book ? 'Anunțuri pentru aceeași ediție' : 'Anunțuri și repere pentru aceeași consolă'}</h3>{content}
  </section>;
  return <details className="listing-valuation"><summary>Estimare de preț</summary>{content}</details>;
}

function ValuationForm({ kind, listing, draft }) {
  const phone = kind === 'handheld';
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const revision = useRef(0);
  const brand = draft?.brand.value;
  const year = phone ? draft?.year.value : undefined;
  useEffect(() => {
    revision.current++;
    setBusy(false);
    setMessage('');
  }, [brand, year]);
  async function submit(event) {
    event.preventDefault();
    const request = ++revision.current;
    const data = Object.fromEntries(new FormData(event.currentTarget));
    for (const [name] of numericFields[kind]) {
      if (data[name] === '') delete data[name];
      else data[name] = Number(data[name]);
    }
    for (const name of phone ? ['supports4g', 'supports5g'] : ['touchscreen']) data[name] = data[name] === 'yes';
    if (phone && data.deviceBrand.trim().toLowerCase() === 'samsung') data.deviceBrand = 'Samsung';
    setBusy(true);
    setMessage('');
    try {
      const estimate = phone ? await listingsApi.estimateHandheld(data) : await listingsApi.estimateLaptop(data);
      if (request !== revision.current) return;
      setMessage(deviceResult(phone, estimate));
    } catch (error) {
      if (request === revision.current) setMessage(describeError(error));
    } finally { if (request === revision.current) setBusy(false); }
  }
  return <form onSubmit={submit} onChange={() => setMessage('')}>
    <fieldset disabled={busy}>
      <legend>Specificațiile dispozitivului</legend>
      <label>Marcă <input required maxLength={100} name={phone ? 'deviceBrand' : 'brand'}
        {...(draft?.brand ?? { defaultValue: listing.attributes?.brand || '' })} /></label>
      {phone ? <label>Sistem de operare <select name="os" required defaultValue=""><option value="">Alege</option>
        {['Android', 'iOS', 'Windows', 'Others'].map(os => <option key={os}>{os}</option>)}</select></label>
        : [['model','Familia modelului',true],['cpu','Procesor',true],['gpu','Placă video',false],['storageType','Tip stocare',false]]
          .map(([name,label,required]) => <label key={name}>{label} <input name={name} required={required} maxLength={100} /></label>)}
      {phone && <p>Specificațiile numerice sunt opționale. Pentru cele omise, modelul folosește medianele din datele de antrenare.</p>}
      {numericFields[kind].map(([name,label]) => <label key={name}>{label} <input type="number"
        {...numericLimits(name, phone)} name={name} required={!phone}
        {...(name === 'releaseYear' ? draft?.year ?? { defaultValue: listing.attributes?.year } : {})} /></label>)}
      {(phone ? [['supports4g','Suportă 4G?'],['supports5g','Suportă 5G?']] : [['touchscreen','Ecran tactil?']])
        .map(([name,label]) => <label key={name}>{label} <select name={name} required defaultValue="">
          <option value="">Alege</option><option value="yes">Da</option><option value="no">Nu</option></select></label>)}
      <button type="submit">{busy ? 'Se calculează…' : draft ? 'Estimează înainte de publicare' : 'Calculează estimarea'}</button>
    </fieldset>
    <p role="status">{message}</p>
  </form>;
}

export default function ListingValuation({ listing, draft }) {
  const { user } = useAuth();
  const [kind, setKind] = useState('');
  const content = user ? <><label>Tip dispozitiv <select value={kind} onChange={event => setKind(event.target.value)}>
      <option value="">Alege</option><option value="handheld">Telefon sau tabletă</option>
      <option value="laptop">Laptop recondiționat</option></select></label>
      {kind && <ValuationForm key={kind} kind={kind} listing={listing} draft={draft} />}</>
      : <Link to="/login">Autentifică-te pentru estimare</Link>;
  if (draft) return <section className="listing-valuation pc-preview">
    <h2>Estimare AI înainte de publicare</h2>
    <p>Opțional. Marca și anul lansării se actualizează și în anunț. Celelalte date sunt folosite doar pentru estimare.</p>
    {content}
  </section>;
  return <details className="listing-valuation"><summary>Estimare AI</summary>{content}</details>;
}
