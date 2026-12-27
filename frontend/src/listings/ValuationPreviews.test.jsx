import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';
import { listingsApi } from '../auth/api.js';
import { ListingForm } from './Listings.jsx';

vi.mock('../auth/AuthContext.jsx', () => ({ useAuth: () => ({ user: { id: 1 } }) }));
vi.mock('../auth/api.js', async original => ({
  ...await original(),
  listingsApi: { categories: vi.fn(), category: vi.fn(), previewBook: vi.fn(), previewConsole: vi.fn(),
    estimateHandheld: vi.fn(), estimateLaptop: vi.fn(), create: vi.fn(), update: vi.fn() },
}));

beforeEach(() => vi.resetAllMocks());

const change = (name, value) => fireEvent.change(screen.getByLabelText(name), { target: { value } });
const preview = () => fireEvent.click(screen.getByRole('button', { name: 'Estimează înainte de publicare' }));
const electronicSpecs = { brand: 'Honor', year: 2020, original_packaging: false };

async function openForm(slug, attrs, edit = false) {
  const category = { id: 3, name: slug, slug, attributes: Object.entries(attrs).map(([code, value]) => ({
    name: code, code, required: slug !== 'electronics' || code === 'brand',
    dataType: typeof value === 'boolean' ? 'BOOLEAN' : typeof value === 'number' ? 'NUMBER' : 'TEXT',
  })) };
  listingsApi.categories.mockResolvedValue([category]);
  listingsApi.category.mockResolvedValue(category);
  const existing = edit ? { categoryId: 3, id: 12, currency: 'RON', price: 99, title: 'Carte', description: 'Bună',
    listingType: 'FIXED_PRICE', attributes: attrs } : undefined;
  render(<MemoryRouter><ListingForm existing={existing} /></MemoryRouter>);
  await screen.findByLabelText('Categorie');
  if (!edit) change('Categorie', '3');
  await screen.findByText('Detalii pentru categoria aleasă');
}

it('previews books by ISBN and condition, excludes the edited listing and copies a local price only on request', async () => {
  listingsApi.previewBook.mockResolvedValue({ amount: 40, currency: 'RON', status: 'LOCAL_ASKING_PRICES', comparableCount: 4 });
  await openForm('books', { isbn: '9789735050597', book_condition: 'Bună', author: 'Autor' }, true);
  preview();
  expect(await screen.findByText(/40,00 RON/)).toBeVisible();
  expect(listingsApi.previewBook).toHaveBeenCalledWith({ categoryId: 3, listingId: 12, currency: 'RON',
    attributes: { isbn: '9789735050597', book_condition: 'Bună' } });
  expect(screen.getByLabelText('Preț (RON)')).toHaveValue(99);
  fireEvent.click(screen.getByText('Folosește prețul estimat'));
  expect(screen.getByLabelText('Preț (RON)')).toHaveValue(40);
  change('ISBN', '9789735091958');
  expect(screen.queryByText(/40,00 RON/)).not.toBeInTheDocument();
  expect(listingsApi.update).not.toHaveBeenCalled();
});

it('ignores a late estimate after a specification changes and leaves auction terms alone', async () => {
  let resolve;
  const estimate = { amount: 40, currency: 'RON', status: 'LOCAL_ASKING_PRICES', comparableCount: 4 };
  listingsApi.previewBook.mockReturnValueOnce(new Promise((done) => { resolve = done; })).mockResolvedValue(estimate);
  await openForm('books', { isbn: '', book_condition: '', author: '' });
  change('Tipul vânzării', 'AUCTION');
  change('ISBN', '9789735050597');
  change('book_condition', 'Bună');
  preview();
  change('book_condition', 'Uzată');
  await act(async () => resolve(estimate));
  expect(screen.queryByText(/40,00 RON/)).not.toBeInTheDocument();
  preview();
  expect(await screen.findByText(/40,00 RON/)).toBeVisible();
  expect(screen.queryByText('Folosește prețul estimat')).not.toBeInTheDocument();
  expect(screen.getByLabelText('Oferta de pornire (RON)')).toHaveValue(1);
  expect(listingsApi.create).not.toHaveBeenCalled();
});

it('keeps the console USD guide separate from a draft in RON and preserves false and zero inputs', async () => {
  listingsApi.previewConsole.mockResolvedValue({ amount: 500, currency: 'USD', basis: 'US_LOOSE_GUIDE', comparableCount: 0 });
  await openForm('game-consoles', { console_model: '', console_condition: '', controller_count: 1, original_packaging: false });
  change('console_model', 'PS5 Disc');
  change('console_condition', 'Bună');
  change('controller_count', '0');
  change('original_packaging', 'false');
  preview();
  expect(await screen.findByText(/500,00 USD/)).toBeVisible();
  expect(listingsApi.previewConsole).toHaveBeenCalledWith({ categoryId: 3, currency: 'RON',
    attributes: { console_model: 'PS5 Disc', console_condition: 'Bună', controller_count: 0, original_packaging: false } });
  expect(screen.queryByText('Folosește prețul estimat')).not.toBeInTheDocument();
  expect(screen.getByLabelText('Preț (RON)')).toHaveValue(null);
  expect(listingsApi.create).not.toHaveBeenCalled();
});

it('uses the phone model without a price and never interprets the normalized score as RON', async () => {
  listingsApi.estimateHandheld.mockResolvedValue({ normalizedUsedPrice: 4.25 });
  await openForm('electronics', electronicSpecs, true);
  change('Tip dispozitiv', 'handheld');
  expect(screen.getByLabelText('Marcă')).toHaveValue('Honor');
  change('Sistem de operare', 'Android');
  change('Suportă 4G?', 'yes');
  change('Suportă 5G?', 'no');
  preview();
  expect(await screen.findByText(/normalizată.*4,25/)).toBeVisible();
  expect(listingsApi.estimateHandheld).toHaveBeenCalledWith({ deviceBrand: 'Honor', os: 'Android', releaseYear: 2020,
    supports4g: true, supports5g: false });
  expect(screen.getByLabelText('Preț (RON)')).toHaveValue(99);
  change('brand', 'Samsung');
  expect(screen.queryByText(/normalizată/)).not.toBeInTheDocument();
  expect(listingsApi.update).not.toHaveBeenCalled();
});

it('keeps the optional laptop calculation independent of publishing and leaves its units explicit', async () => {
  listingsApi.estimateLaptop.mockResolvedValue({ estimatedListedPrice: 953.71 });
  listingsApi.create.mockResolvedValue({ id: 42 });
  await openForm('electronics', electronicSpecs);
  change('Tip dispozitiv', 'laptop');
  change('Marcă', 'Lenovo');
  change('Familia modelului', 'IdeaPad');
  change('Procesor', 'Intel Core i7');
  change('RAM (GB)', '16');
  change('Stocare (GB)', '512');
  change('Diagonală (inch)', '15.6');
  change('Ecran tactil?', 'no');
  preview();
  expect(await screen.findByText(/953,71.*neconfirmată/)).toBeVisible();
  expect(listingsApi.estimateLaptop).toHaveBeenCalledWith(expect.objectContaining({
    brand: 'Lenovo', ramGb: 16, storageGb: 512, screenInches: 15.6, touchscreen: false,
  }));
  expect(listingsApi.create).not.toHaveBeenCalled();
  change('Procesor', '');
  change('Titlu', 'Laptop');
  change('Descriere', 'Detalii');
  change('Preț (RON)', '1200');
  fireEvent.click(screen.getByRole('button', { name: 'Publică anunțul' }));
  await waitFor(() => expect(listingsApi.create).toHaveBeenCalledWith(expect.objectContaining({
    attributes: { brand: 'Lenovo' }, price: 1200,
  })));
});
