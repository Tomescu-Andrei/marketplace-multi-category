import { useState } from 'react';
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

function priceIn(amount, currency) {
  return new Intl.NumberFormat('ro-RO', { style: 'currency', currency, currencyDisplay: 'code' }).format(amount);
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
      : <p>Reper AI de catalog (PCPartPicker, 2025): <strong>{priceIn(catalogUsd, 'USD')}</strong>
        {catalogRon != null && <> ≈ <strong>{priceIn(catalogRon, 'RON')}</strong>.
          Interval istoric estimat: {priceIn(result.catalogLowRon, 'RON')} – {priceIn(result.catalogHighRon, 'RON')}
          {' '}(curs BCE din {result.exchangeRateDate.split('-').reverse().join('.')})</>}.
        Estimarea istorică nu ține cont de uzură sau vechime.</p>}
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
  if (draft) return <section className="listing-valuation pc-preview">{content}</section>;
  return <details className="listing-valuation">
    <summary>Estimare AI și prețuri locale</summary>
    {content}
  </details>;
}

export function ComparableValuation({ listing, book = false }) {
  const { user } = useAuth();
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  async function estimate() {
    setBusy(true);
    try {
      const result = book ? await listingsApi.estimateBook(listing.id) : await listingsApi.estimateConsole(listing.id);
      if (book && result.status === 'MISSING_ATTRIBUTES') {
        setMessage('Pentru estimare, anunțul trebuie să conțină ISBN-ul și starea cărții.');
      } else if (book && result.amount == null) {
        setMessage(`Oferte comparabile: ${result.comparableCount} din minimum 3 pentru aceeași ediție și monedă.`);
      } else if (result.amount == null) {
        setMessage('Sunt necesare cel puțin trei alte anunțuri comparabile pentru această consolă.');
      } else {
        const price = new Intl.NumberFormat('ro-RO', { style: 'currency', currency: result.currency }).format(result.amount);
        setMessage(result.basis === 'US_LOOSE_GUIDE'
          ? `Reper PriceCharting (SUA, 7 decembrie 2026), model fără cutie: ${price}.`
          : `Estimare: ${price}, pe baza a ${result.comparableCount} anunțuri similare.`);
      }
    } catch (error) { setMessage(describeError(error)); }
    finally { setBusy(false); }
  }
  return <details className="listing-valuation"><summary>Estimare de preț</summary>
    {user ? <button type="button" disabled={busy} onClick={estimate}>{busy ? 'Se calculează…' : (book ? 'Estimează cartea' : 'Estimează consola')}</button>
      : <Link to="/login">Autentifică-te pentru estimare</Link>}
    <p role="status">{message}</p></details>;
}

function ValuationForm({ kind, listing }) {
  const phone = kind === 'handheld';
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  async function submit(event) {
    event.preventDefault();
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
      const value = phone ? estimate.normalizedUsedPrice : estimate.estimatedListedPrice;
      setMessage(phone ? `Scor estimat: ${value.toLocaleString('ro-RO')}`
        : `Preț estimat pe scala ofertelor PCComponentes: ${value.toLocaleString('ro-RO')}. Moneda sursei este neconfirmată.`);
    } catch (error) {
      setMessage(describeError(error));
    } finally { setBusy(false); }
  }
  return <form onSubmit={submit} onChange={() => setMessage('')}>
    <fieldset disabled={busy}>
      <legend>Specificațiile dispozitivului</legend>
      <label>Marcă <input required maxLength={100} name={phone ? 'deviceBrand' : 'brand'} defaultValue={listing.attributes?.brand || ''} /></label>
      {phone ? <label>Sistem de operare <select name="os" required defaultValue=""><option value="">Alege</option>
        {['Android', 'iOS', 'Windows', 'Others'].map(os => <option key={os}>{os}</option>)}</select></label>
        : [['model','Familia modelului',true],['cpu','Procesor',true],['gpu','Placă video',false],['storageType','Tip stocare',false]]
          .map(([name,label,required]) => <label key={name}>{label} <input name={name} required={required} maxLength={100} /></label>)}
      {numericFields[kind].map(([name,label]) => <label key={name}>{label} <input type="number" step="any"
        min="0" name={name} required={!phone} defaultValue={name === 'releaseYear' ? listing.attributes?.year : undefined} /></label>)}
      {(phone ? [['supports4g','Suportă 4G?'],['supports5g','Suportă 5G?']] : [['touchscreen','Ecran tactil?']])
        .map(([name,label]) => <label key={name}>{label} <select name={name} required defaultValue="">
          <option value="">Alege</option><option value="yes">Da</option><option value="no">Nu</option></select></label>)}
      <button type="submit">{busy ? 'Se calculează…' : 'Calculează estimarea'}</button>
    </fieldset>
    <p role="status">{message}</p>
  </form>;
}

export default function ListingValuation({ listing }) {
  const { user } = useAuth();
  const [kind, setKind] = useState('');
  return <details className="listing-valuation"><summary>Estimare AI</summary>
    {user ? <><label>Tip dispozitiv <select value={kind} onChange={event => setKind(event.target.value)}>
      <option value="">Alege</option><option value="handheld">Telefon sau tabletă</option>
      <option value="laptop">Laptop recondiționat</option></select></label>
      {kind && <ValuationForm key={kind} kind={kind} listing={listing} />}</>
      : <Link to="/login">Autentifică-te pentru estimare</Link>}
  </details>;
}
