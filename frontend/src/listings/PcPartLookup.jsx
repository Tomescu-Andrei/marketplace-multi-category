import { useEffect, useRef, useState } from 'react';
import Field from '../components/Field.jsx';
import { describeError, listingsApi } from '../auth/api.js';

export default function PcPartLookup({ category, onSelect }) {
  const [query, setQuery] = useState('');
  const [results, setResults] = useState([]);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const pending = useRef(null);
  useEffect(() => () => pending.current?.abort(), []);

  async function search() {
    if (busy || query.trim().length < 2) return;
    const request = new AbortController();
    pending.current = request;
    setBusy(true);
    setResults([]);
    setMessage('');
    try {
      const items = await listingsApi.lookupPcPart(category.slug, query.trim(), { signal: request.signal });
      if (request.signal.aborted) return;
      setResults(items);
      setMessage(items.length ? 'Alege varianta care va înlocui specificațiile tehnice.'
        : 'Modelul nu a fost găsit. Poți completa specificațiile manual.');
    } catch (error) {
      if (!request.signal.aborted) setMessage(describeError(error));
    } finally {
      if (!request.signal.aborted) setBusy(false);
    }
  }

  return <section className="book-lookup pc-lookup" aria-label="Catalog de componente">
    <div>
      <Field label="Caută modelul în catalog" value={query} maxLength={100}
        onChange={event => {
          pending.current?.abort();
          setQuery(event.target.value);
          setResults([]);
          setMessage('');
          setBusy(false);
        }}
        onKeyDown={event => {
          if (event.key === 'Enter') { event.preventDefault(); search(); }
        }} />
      <button type="button" className="primary-button" disabled={busy || query.trim().length < 2}
        onClick={search}>{busy ? 'Se caută…' : 'Caută specificații'}</button>
    </div>
    <p role="status">{message || 'Opțional. Găsește specificațiile după numele produsului.'}</p>
    {results.map(({ name, attributes }, index) => <button key={index} type="button" className="pc-option"
      onClick={() => {
        onSelect(attributes);
        setResults([]);
        setMessage(`Am completat specificațiile pentru ${name}. Verifică valorile înainte de publicare.`);
      }}>
      <strong>{name}</strong>
      <span>{category.attributes.filter(({ code }) => code !== 'brand' && code !== 'part_model' && attributes[code] != null)
        .map(field => `${field.name}: ${attributes[field.code]}`).join(' · ')}</span>
    </button>)}
  </section>;
}
