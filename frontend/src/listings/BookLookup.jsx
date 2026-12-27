import { useEffect, useRef, useState } from 'react';
import { Search } from 'lucide-react';
import Field from '../components/Field.jsx';
import { listingsApi } from '../auth/api.js';

export const bookFields = {
  author: { label: 'Autor' },
  publisher: { label: 'Editură' },
  publication_year: { label: 'Anul publicării', max: 9999 },
  language: { label: 'Limba' },
  page_count: { label: 'Număr de pagini', max: 2147483647 },
};

export default function BookLookup({ initialIsbn, onResult }) {
  const [isbn, setIsbn] = useState(initialIsbn ?? '');
  const [loading, setLoading] = useState(false);
  const [message, setMessage] = useState('');
  const pending = useRef(null);
  useEffect(() => () => pending.current?.abort(), []);

  function change(event) {
    pending.current?.abort();
    setIsbn(event.target.value);
    setLoading(false);
    setMessage('');
    onResult({});
  }

  async function lookup() {
    const value = isbn.replace(/[\s-]/g, '').toUpperCase();
    if (!/^(?:\d{9}[\dX]|97[89]\d{10})$/.test(value)) {
      setMessage('Verifică ISBN-ul. Introdu un cod ISBN-10 sau ISBN-13.');
      return;
    }
    const controller = new AbortController();
    pending.current = controller;
    setLoading(true);
    setMessage('Se caută ediția în Open Library…');
    try {
      const book = await listingsApi.lookupBook(value, { signal: controller.signal });
      if (controller.signal.aborted) return;
      onResult({
        title: book.title, author: book.author, publisher: book.publisher,
        publication_year: book.publicationYear, language: book.language, page_count: book.pageCount,
      });
      setMessage('Ediție găsită în Open Library. Verifică datele completate. Am păstrat valorile introduse de tine.');
    } catch (error) {
      if (controller.signal.aborted) return;
      if (error.status === 400) setMessage('ISBN invalid. Verifică cifrele sau lasă câmpul gol.');
      else if (error.status === 404) setMessage('Ediția nu a fost găsită în Open Library. Poți completa datele manual.');
      else if (error.status === 401) setMessage('Sesiunea a expirat. Autentifică-te din nou.');
      else setMessage('Căutarea nu este disponibilă momentan. Încearcă din nou sau completează datele manual.');
    } finally {
      if (!controller.signal.aborted) setLoading(false);
    }
  }

  return <section className="book-lookup" aria-label="Căutare în Open Library">
    <div>
      <Field label="ISBN" name="attributes.isbn" value={isbn} onChange={change}
        placeholder="ISBN-10 sau ISBN-13" maxLength={32}
        onKeyDown={(event) => {
          if (event.key === 'Enter') {
            event.preventDefault();
            if (!loading && isbn.trim()) lookup();
          }
        }} />
      <button type="button" className="primary-button" disabled={loading || !isbn.trim()} onClick={lookup}>
        <Search size={16} aria-hidden="true" />{loading ? 'Se caută…' : 'Caută cartea'}
      </button>
    </div>
    <p role="status">{message || 'Opțional. Folosește Open Library pentru a completa automat câmpurile libere.'}</p>
  </section>;
}
