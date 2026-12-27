import { useId } from 'react';

// Keep a single categoryId in the URL, form and API. A group can be searched directly.
export function isGroup(items, categoryId) {
  return !!categoryId && items?.some(item => item.parentId === Number(categoryId));
}

export default function CategoryPicker({ items = [], value, onChange, required = false }) {
  const id = useId();
  const selected = items.find(item => item.id === Number(value));
  const group = selected?.parentId ?? selected?.id;
  const children = group ? items.filter(item => item.parentId === group) : [];
  const grouped = items.some(item => item.parentId != null);
  return <>
    <input type="hidden" name="categoryId" value={value} />
    <div className="field">
      <label htmlFor={id}>Categorie</label>
      <select id={id} disabled={!items.length} value={group ?? ''} required={required}
        onChange={event => onChange(event.target.value)}>
        <option value="">{required ? 'Alege categoria' : 'Toate categoriile'}</option>
        {items.filter(item => item.parentId == null).map(item =>
          <option key={item.id} value={item.id}>{item.name}</option>)}
      </select>
    </div>
    {grouped && <div className="field">
      <label htmlFor={id + '-sub'}>Subcategorie</label>
      <select id={id + '-sub'} disabled={!children.length} required={required}
        value={selected?.parentId == null ? '' : value}
        onChange={event => onChange(event.target.value || String(group))}>
        <option value="">{required ? 'Alege subcategoria' : 'Toate subcategoriile'}</option>
        {children.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
      </select>
    </div>}
  </>;
}
