import { useEffect, useState } from 'react';
import { Heart } from 'lucide-react';
import { useAuth } from '../auth/AuthContext.jsx';
import { activityApi } from '../auth/api.js';

// Resolve one batch of visible listings without attaching private data to public responses.
export function useFavoriteIds(ids) {
  const { user } = useAuth();
  const query = ids.join(',');
  const key = user && query ? user.id + ':' + query : null;
  const [result, setResult] = useState(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (!key) {
      setResult(null);
      return;
    }
    const controller = new AbortController();
    activityApi.favoriteIds(query, { signal: controller.signal }).then(
      (saved) => { if (!controller.signal.aborted) setResult({ key, saved }); },
      () => { if (!controller.signal.aborted) setResult({ key, failed: true }); },
    );
    return () => controller.abort();
  }, [key, query, attempt]);

  return {
    saved: result?.key === key ? result.saved : null,
    failed: result?.key === key && result.failed,
    retry: () => setAttempt((n) => n + 1),
    update: (id, save) => setResult((current) => current?.key === key && current.saved
      ? { key, saved: save ? [...current.saved, id] : current.saved.filter((item) => item !== id) }
      : current),
  };
}

export function FavoriteButton({ listing, saved, onChange }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  async function toggle() {
    setBusy(true);
    setError('');
    try {
      await activityApi.setFavorite(listing.id, !saved);
      onChange(listing.id, !saved);
    } catch (problem) {
      setError(problem.status === 401 ? 'Autentifică-te din nou pentru a salva anunțul.'
        : problem.status === 404 ? 'Anunțul nu mai este disponibil.' : 'Nu am putut actualiza favoritele. Încearcă din nou.');
    } finally { setBusy(false); }
  }
  const action = saved ? 'Elimină din favorite' : 'Adaugă la favorite';
  return <div className="favorite-action">
    <button type="button" disabled={busy} onClick={toggle} aria-pressed={saved}
      aria-label={action + ' · ' + listing.title}>
      <Heart size={18} fill={saved ? 'currentColor' : 'none'} aria-hidden="true" />{action}
    </button>
    {error && <p role="alert">{error}</p>}
  </div>;
}
