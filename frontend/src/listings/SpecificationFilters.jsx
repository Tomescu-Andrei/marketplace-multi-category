import Field from '../components/Field.jsx';

const conditions = ['Nouă', 'Ca nouă', 'Bună', 'Uzată', 'Defectă'];
export const conditionOptions = {
  part_condition: conditions, item_condition: conditions,
  console_condition: ['Ca nouă', 'Bună', 'Uzată', 'Defectă'],
  book_condition: ['Uzată', 'Bună', 'Foarte bună', 'Ca nouă'],
};
const labels = { brand: 'Marcă', year: 'An', author: 'Autor', original_packaging: 'Ambalaj original' };

export function validateRanges(values, category) {
  for (const { code, dataType, name } of category?.attributes ?? []) {
    if (dataType !== 'NUMBER') continue;
    const min = values.get('minSpec.' + code);
    const max = values.get('maxSpec.' + code);
    if (min && max && Number(min) > Number(max)) {
      return (labels[code] || name) + ' — valoarea minimă depășește valoarea maximă.';
    }
  }
  return '';
}

export default function SpecificationFilters({ category }) {
  if (!category.attributes.length) return null;
  return <fieldset className="spec-filters">
    <legend>Specificații pentru {category.name}</legend>
    <div>{category.attributes.map(({ name, code, dataType }) => {
      const label = labels[code] || name;
      if (dataType === 'NUMBER') return <fieldset key={code} className="spec-range">
        <legend>{label}</legend>
        <input aria-label={label + ' minim'} name={'minSpec.' + code} type="number" step="any" placeholder="Minim" />
        <input aria-label={label + ' maxim'} name={'maxSpec.' + code} type="number" step="any" placeholder="Maxim" />
      </fieldset>;
      const choices = dataType === 'BOOLEAN' ? ['true', 'false'] : conditionOptions[code];
      if (choices) return <div key={code} className="field">
        <label htmlFor={'spec-' + code}>{label}</label>
        <select id={'spec-' + code} name={'spec.' + code}>
          <option value="">Oricare</option>
          {choices.map((choice) => <option key={choice} value={choice}>
            {choice === 'true' ? 'Da' : choice === 'false' ? 'Nu' : choice}
          </option>)}
        </select>
      </div>;
      const suggestions = category.suggestions?.[code];
      return <div key={code}>
        <Field label={label} name={'spec.' + code} maxLength={code === 'isbn' ? 32 : 1000}
          list={suggestions?.length ? 'filter-' + code : undefined}
          placeholder={code === 'isbn' ? 'ISBN-10 sau ISBN-13' : 'Caută…'} />
        {suggestions?.length > 0 && <datalist id={'filter-' + code}>
          {suggestions.map((value) => <option key={value} value={value} />)}
        </datalist>}
      </div>;
    })}</div>
  </fieldset>;
}
