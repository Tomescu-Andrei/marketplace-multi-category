import { useRef, useState } from 'react';
import { ChevronLeft, ChevronRight, Maximize2, X } from 'lucide-react';

export default function ListingGallery({ title, images }) {
  const [selected, setSelected] = useState(0);
  const dialog = useRef(null);
  const multiple = images.length > 1;
  const caption = `${title} — poza ${selected + 1} din ${images.length}`;

  function step(direction) {
    setSelected((index) => (index + direction + images.length) % images.length);
  }

  return <section className="listing-gallery" aria-label="Fotografiile anunțului">
    <button className="gallery-main" type="button" onClick={() => dialog.current.showModal()}
      aria-label={`Mărește poza ${selected + 1}`}>
      <img src={images[selected]} alt={caption} />
      <span><Maximize2 size={17} aria-hidden="true" /> Mărește</span>
    </button>
    {multiple && <div className="gallery-thumbnails" aria-label="Alege poza">
      {images.map((url, index) => <button key={url} type="button" aria-pressed={selected === index}
        aria-label={`Arată poza ${index + 1}`} onClick={() => setSelected(index)}>
        <img src={url} alt="" loading="lazy" />
      </button>)}
    </div>}
    <dialog className="gallery-dialog" ref={dialog} aria-label="Fotografie mărită" onKeyDown={(event) => {
      if (!multiple) return;
      if (event.key === 'ArrowLeft') step(-1);
      if (event.key === 'ArrowRight') step(1);
    }}>
      <div className="gallery-controls">
        {multiple && <button type="button" onClick={() => step(-1)} aria-label="Poza anterioară"><ChevronLeft aria-hidden="true" /></button>}
        <span aria-live="polite">{selected + 1} / {images.length}</span>
        {multiple && <button type="button" onClick={() => step(1)} aria-label="Poza următoare"><ChevronRight aria-hidden="true" /></button>}
        <button type="button" autoFocus onClick={() => dialog.current.close()} aria-label="Închide poza mărită"><X aria-hidden="true" /></button>
      </div>
      <img src={images[selected]} alt={caption} />
    </dialog>
  </section>;
}
