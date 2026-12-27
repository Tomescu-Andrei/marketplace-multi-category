import { useEffect, useState } from 'react';
import { Activity, RefreshCw } from 'lucide-react';
import { overviewApi, describeError } from './auth/api.js';
import './AiDashboard.css';

const titles = { handheld: 'Telefoane și tablete', laptops: 'Laptopuri recondiționate', 'graphics-cards': 'Plăci video',
  monitors: 'Monitoare', ram: 'Memorie RAM', processors: 'Procesoare', motherboards: 'Plăci de bază', ssds: 'SSD-uri', hdds: 'HDD-uri' };
const features = { brand: 'Marcă', gpu_model: 'Model GPU', screen_inches: 'Diagonală', width_px: 'Lățime', height_px: 'Înălțime',
  refresh_hz: 'Frecvență', panel_type: 'Panou', speed_mts: 'Viteză', modules: 'Număr module', module_gb: 'Capacitate pe modul',
  ddr_type: 'Generație', core_count: 'Nuclee', base_clock_ghz: 'Frecvență de bază', tdp_w: 'TDP', microarchitecture: 'Arhitectură',
  part_model: 'Model', memory_slots: 'Sloturi', max_memory_gb: 'RAM maxim', socket: 'Socket', chipset: 'Chipset',
  board_format: 'Format placă', capacity_gb: 'Capacitate', drive_interface: 'Interfață', drive_format: 'Format', rpm: 'Turație' };
const fmt = (n, decimals = 2) => n == null ? '—' : n.toLocaleString('ro-RO', { maximumFractionDigits: decimals });
const rate = (n, total) => total ? fmt(n * 100 / total, 1) + '%' : '—';
const segment = s => [s.category, s.type === 'AUCTION' ? 'Licitații' : 'Preț fix', s.version].join(' · ');
const sum = (rows, key) => rows.reduce((total, row) => total + row[key], 0);

function Bars({ rows }) {
  const max = Math.max(...rows.map(([, value]) => Math.abs(value))) || 1;
  return <dl className="ai-bars">{rows.map(([name, value]) => <div key={name}>
    <dt>{name}</dt><dd><span style={{ width: Math.abs(value) / max * 100 + '%' }} /></dd><dd>{fmt(value, 3)}</dd>
  </div>)}</dl>;
}

function Experiments({ rows }) {
  const [slug, select] = useState(rows.find(r => r.slug === 'ram')?.slug ?? rows[0]?.slug);
  const variants = rows.filter(r => r.slug === slug);
  const model = variants.find(r => r.active);
  if (!model) return null;
  const unit = { SOURCE: 'scala sursei, monedă neconfirmată', NORMALIZED: 'scor normalizat' }[model.unit] || model.unit;
  const factors = Object.entries(model.importance || {}).sort((a, b) => b[1] - a[1]);
  return <section className="ai-panel">
    <div className="ai-heading"><h2>Modele pe date externe</h2>
      <select aria-label="Categorie experimentală" value={slug} onChange={event => select(event.target.value)}>
        {rows.filter(r => r.active).map(r => <option key={r.slug} value={r.slug}>{titles[r.slug] || r.slug}</option>)}
      </select>
    </div>
    <p>{model.rows} exemple de test · {unit} · {model.version}{model.trainedOn && ' · ' + model.trainedOn}</p>
    <div className="ai-grid">
      <div><h3>Eroare absolută medie (MAE)</h3>
        <Bars rows={[[ 'Mediană', model.medianMae ], ...variants.map(r => [r.algorithm, r.mae])]} />
        <p>O eroare mai mică indică o estimare mai apropiată de valoarea din setul de test.</p></div>
      {factors.length > 0 && <div><h3>Importanța specificațiilor</h3>
        <Bars rows={factors.map(([key, value]) => [features[key] || key, value])} />
        <p>Modificarea MAE când valorile fiecărui atribut sunt amestecate aleatoriu.</p></div>}
    </div>
    <div className="ai-scroll"><table><thead><tr>{['Algoritm', 'Exemple', 'MAE', 'RMSE', 'R²', 'p95 (µs)'].map(h => <th key={h}>{h}</th>)}</tr></thead>
      <tbody>{variants.map(r => <tr key={r.version}>
        <th>{r.algorithm} {r.active && <small>Activ</small>}</th><td>{r.rows}</td><td>{fmt(r.mae, 3)}</td>
        <td>{fmt(r.rmse, 3)}</td><td>{fmt(r.r2, 3)}</td><td>{fmt(r.p95Micros)}</td>
      </tr>)}</tbody></table></div>
    <p>Timpii Java provin din teste locale. Linia indică o valoare indisponibilă. Rezultatele externe nu măsoară precizia în lei.</p>
  </section>;
}

function Trends({ rows, currency }) {
  const [index, setIndex] = useState(null);
  if (!rows.length) return <p>Nu există predicții evaluate în ultimele 250 de vânzări cu estimare pentru această selecție.</p>;
  const max = Math.max(...rows.flatMap(r => [r.actual, r.prediction]));
  const x = i => rows.length === 1 ? 250 : 8 + 484 * i / (rows.length - 1);
  const y = n => 150 - 140 * n / max;
  const selected = Math.min(index ?? rows.length - 1, rows.length - 1);
  const point = rows[selected];
  const errors = rows.map(r => Math.abs(r.prediction / r.actual - 1) * 100);
  return <div className="ai-grid">
    <div><h3>Estimare și preț final · {currency}</h3>
      <svg viewBox="0 0 500 164" aria-label="Estimări și rezultate în ordine cronologică" role="img">
        {[10, 80, 150].map(v => <path key={v} d={'M8 ' + v + 'h484'} stroke="currentColor" opacity=".14" />)}
        <path d={'M' + x(selected) + ' 0v160'} stroke="currentColor" strokeDasharray="4 4" opacity=".6" />
        {['prediction', 'actual'].map(k => <g key={k} className={'ai-' + k}>
          <polyline stroke="currentColor" strokeWidth="2.5" points={rows.map((r, i) => x(i) + ',' + y(r[k])).join(' ')} fill="none" />
          <circle cx={x(selected)} cy={y(point[k])} r="5" fill="currentColor" />
        </g>)}
      </svg>
      <input type="range" min="0" max={rows.length - 1} value={selected} aria-label="Tranzacție" onChange={e => setIndex(+e.target.value)} />
      <p aria-live="polite">{new Date(point.soldAt).toLocaleDateString('ro-RO', { timeZone: 'Europe/Bucharest' })} · <b className="ai-prediction">
        Estimat {fmt(point.prediction)}</b> · <b className="ai-actual">Final {fmt(point.actual)}</b></p>
    </div>
    <div><h3>Eroare relativă absolută</h3>
      <Bars rows={[[0, 10], [10, 20], [20, 30], [30, Infinity]].map(([a,b]) =>
        [b === Infinity ? '≥ 30%' : a + ' – <' + b + '%', errors.filter(n => n >= a && n < b).length])} />
      <p>{rows.length} rezultate din ultimele 250 de vânzări evaluate pe platformă. Prețurile fixe sunt raportate de vânzători.</p>
    </div>
  </div>;
}

function LocalResults({ report }) {
  const [currency, setCurrency] = useState('RON');
  const [filter, select] = useState('');
  const rows = report.segments.filter(s => s.currency === currency);
  const choices = [...new Set(['RON', ...report.segments.map(s => s.currency)])];
  const scored = rows.filter(s => s.predicted > 0);
  const focus = scored.find(s => segment(s) === filter) ?? scored[0];
  const points = focus ? report.recent.filter(r => r.currency === currency && segment(r) === segment(focus)).reverse() : [];
  return <section className="ai-panel">
    <div className="ai-heading"><h2>Rezultate pe piața locală</h2>
      <select value={currency} aria-label="Monedă" onChange={e => { setCurrency(e.target.value); select(''); }}>
        {choices.map(c => <option key={c}>{c}</option>)}
      </select>
    </div>
    <div className="ai-kpis">{[['Anunțuri analizate', sum(rows, 'listings')], ['Estimări', sum(rows, 'estimates')],
      ['Acoperire', rate(sum(rows, 'estimates'), sum(rows, 'listings'))], ['Vânzări cu estimare', sum(rows, 'predicted')]].map(([name,value]) =>
      <div key={name}>{name}<strong>{value}</strong></div>)}</div>
    {!rows.length ? <p>Publică anunțuri în {currency} pentru a începe colectarea. Rezultatele apar după înregistrarea vânzărilor.</p> :
      <><div className="ai-scroll"><table><thead><tr>{['Categorie · format · model', 'Estimări', 'Vânzări evaluate', 'MAE','RMSE','R²','p95 (µs)'].map(h => <th key={h}>{h}</th>)}</tr></thead>
        <tbody>{rows.map(s => <tr key={segment(s)}><th>{segment(s)}</th>
          <td>{s.estimates} / {s.listings}</td><td>{s.predicted} / {s.sold}</td>
          <td>{fmt(s.mae)}</td><td>{fmt(s.rmse)}</td><td>{fmt(s.r2, 4)}</td><td>{fmt(s.p95Micros)}</td>
        </tr>)}</tbody></table></div>
        <p>Ultima evaluare salvată pentru fiecare anunț. Erorile includ doar vânzări ulterioare estimării. Latența exclude interogările SQL.</p>
        {focus && <><select aria-label="Serie de tranzacții" value={segment(focus)} onChange={e => select(e.target.value)}>
          {scored.map(s => <option key={segment(s)}>{segment(s)}</option>)}
        </select><Trends key={currency + segment(focus)} rows={points} currency={currency} /></>}
      </>}
  </section>;
}

export default function AiDashboard() {
  const [attempt, retry] = useState(0);
  const [report, setReport] = useState(null);
  const [error, setError] = useState('');
  useEffect(() => {
    document.title = 'Evaluare AI · Piața';
    const controller = new AbortController();
    const { signal } = controller;
    setError(''); setReport(null);
    overviewApi.ai({ signal }).then(data => { if (!signal.aborted) setReport(data); })
      .catch(e => { if (!signal.aborted) setError(describeError(e)); });
    return () => controller.abort();
  }, [attempt]);
  return <div className="ai-report">
    <div className="ai-heading"><h1><Activity aria-hidden="true" /> Evaluare AI</h1>
      <button className="market-link" onClick={() => retry(n => n + 1)}><RefreshCw size={16}/> Actualizează</button></div>
    {error ? <p role="alert">{error}</p> : report ? <><LocalResults report={report} /><Experiments rows={report.experiments} /></>
      : <p role="status">Se încarcă evaluările…</p>}
  </div>;
}
