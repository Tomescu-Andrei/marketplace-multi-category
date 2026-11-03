import { useEffect, useState } from 'react';
import { ImagePlus } from 'lucide-react';

function PhotoPreview({ file }) {
  const [url, setUrl] = useState('');
  useEffect(() => {
    const preview = URL.createObjectURL(file);
    setUrl(preview);
    return () => URL.revokeObjectURL(preview);
  }, [file]);
  return url && <img src={url} alt={file.name} />;
}

export default function ListingPhotos({ photos, onChange }) {
  const [error, setError] = useState('');

  function addPhotos(event) {
    const files = Array.from(event.target.files);
    event.target.value = '';
    if (photos.length + files.length > 5) {
      setError('Poți adăuga cel mult 5 poze.');
      return;
    }
    if (files.some((file) => !['image/jpeg', 'image/png'].includes(file.type) ||
        file.size === 0 || file.size > 5 * 1024 * 1024)) {
      setError('Alege imagini JPEG sau PNG de maximum 5 MB fiecare.');
      return;
    }
    setError('');
    onChange([...photos, ...files.map((file) => ({ file, id: crypto.randomUUID() }))]);
  }

  return <fieldset className="listing-photos">
    <legend>Poze</legend>
    <p id="photo-rules">Până la 5 imagini JPEG sau PNG, maximum 5 MB fiecare. Prima poză apare în listă.</p>
    <label className="photo-picker">
      <ImagePlus size={20} aria-hidden="true" />
      <span>Adaugă poze</span>
      <input type="file" accept="image/jpeg,image/png" multiple onChange={addPhotos} aria-describedby="photo-rules" />
    </label>
    {error && <p className="notice error" role="alert">{error}</p>}
    {photos.length > 0 && <ul className="photo-grid">
      {photos.map((photo, index) => <li key={photo.id}>
        {photo.file ? <PhotoPreview file={photo.file} /> : <img src={photo.url} alt={photo.name} />}
        {index === 0 ? <strong>Copertă</strong> : <button type="button" className="market-link"
          aria-label={`Alege ${photo.file?.name ?? photo.name} ca poză de copertă`}
          onClick={() => onChange([photo, ...photos.filter((item) => item !== photo)])}>Alege copertă</button>}
        <button type="button" className="market-link" aria-label={`Elimină ${photo.file?.name ?? photo.name}`} onClick={() => {
          setError('');
          onChange(photos.filter((item) => item !== photo));
        }}>Elimină</button>
      </li>)}
    </ul>}
  </fieldset>;
}
