import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';
import { listingsApi, overviewApi, tradingApi } from '../auth/api.js';
import { Home } from '../Overview.jsx';
import { ListingCatalog, ListingForm } from './Listings.jsx';

vi.mock('../auth/AuthContext.jsx', () => ({ useAuth: () => ({ user: { id: 1 } }) }));
vi.mock('../auth/api.js', async original => ({
  ...await original(),
  listingsApi: { categories: vi.fn(), category: vi.fn(), list: vi.fn(), estimateHandheld: vi.fn(),
    estimateLaptop: vi.fn(), create: vi.fn() },
  overviewApi: { home: vi.fn() }, tradingApi: { suggestions: vi.fn(), preview: vi.fn() },
}));

const field = (code, name, dataType = 'TEXT', required = false) => ({ code, name, dataType, required });
const shared = [field('brand', 'Marcă', 'TEXT', true), field('model', 'Model', 'TEXT', true),
  field('item_condition', 'Stare', 'TEXT', true), field('ram_gb', 'RAM', 'NUMBER'), field('storage_gb', 'Stocare', 'NUMBER')];
const mobile = { id: 10, name: 'Telefoane și gadgeturi', slug: 'mobile', parentId: null, active: 2, attributes: shared.slice(0, 1) };
const computers = { id: 11, name: 'Calculatoare', slug: 'computers', parentId: null, active: 0, attributes: [] };
const phones = { id: 22, name: 'Smartphone-uri', slug: 'smartphones', parentId: 10, active: 2,
  attributes: [...shared, field('supports_4g', '4G', 'BOOLEAN'), field('supports_5g', '5G', 'BOOLEAN'),
    field('os', 'Sistem de operare'), field('days_used', 'Zile', 'NUMBER')] };
const laptops = { id: 23, name: 'Laptopuri', slug: 'laptops', parentId: 11, active: 0,
  attributes: [...shared, field('cpu', 'Procesor'), field('screen_inches', 'Diagonală', 'NUMBER'), field('touchscreen', 'Ecran tactil', 'BOOLEAN')] };
const items = [phones, laptops, mobile, computers];
const change = (name, value) => fireEvent.change(screen.getByLabelText(name), { target: { value } });

beforeEach(() => {
  vi.resetAllMocks();
  listingsApi.categories.mockResolvedValue(items);
  listingsApi.category.mockImplementation(async id => items.find(c => c.id === Number(id)));
  listingsApi.list.mockResolvedValue([]);
});

it('shows category totals and a collapsible directory with links to individual products', async () => {
  overviewApi.home.mockResolvedValue({ categories: items });
  render(<MemoryRouter><Home /></MemoryRouter>);
  expect(await screen.findByRole('link', { name: /Telefoane și gadgeturi.*2 anunțuri/ }))
    .toHaveAttribute('href', '/anunturi?categoryId=10');
  fireEvent.click(screen.getByText('Toate subcategoriile (2)'));
  expect(screen.getByRole('link', { name: /Smartphone-uri/ })).toHaveAttribute('href', '/anunturi?categoryId=22');
});

it('restores a leaf from a link and clears specific filters when searching its entire group', async () => {
  render(<MemoryRouter initialEntries={['/anunturi?categoryId=22']}><ListingCatalog /></MemoryRouter>);
  await screen.findByLabelText('4G');
  expect(screen.getByLabelText('Categorie')).toHaveValue('10');
  expect(screen.getByLabelText('Subcategorie')).toHaveValue('22');
  change('4G', 'false');
  change('Stare', 'Bună');
  fireEvent.click(screen.getByText('Caută'));
  const query = () => new URLSearchParams(listingsApi.list.mock.calls.at(-1)[1]);
  expect(Object.fromEntries(query())).toMatchObject({ categoryId: '22', 'spec.supports_4g': 'false', 'spec.item_condition': 'Bună' });
  change('Subcategorie', '');
  change('Caută după titlu', 'Galaxy');
  await screen.findByLabelText('Marcă');
  fireEvent.click(screen.getByText('Caută'));
  expect(query().getAll('categoryId')).toEqual(['10']);
  expect(query().has('spec.supports_4g')).toBe(false);
  expect(screen.queryByLabelText('Stare')).not.toBeInTheDocument();
});

it('requires a leaf and persists the same typed phone specs used in the model, including false and zero', async () => {
  listingsApi.estimateHandheld.mockResolvedValue({ normalizedUsedPrice: 4.25 });
  listingsApi.create.mockResolvedValue({ id: 100 });
  render(<MemoryRouter><ListingForm /></MemoryRouter>);
  await screen.findByLabelText('Categorie');
  change('Categorie', '10');
  expect(screen.getByRole('button', { name: 'Publică anunțul' })).toBeDisabled();
  expect(listingsApi.category).not.toHaveBeenCalled();
  change('Subcategorie', '22');
  await screen.findByLabelText('4G');
  change('Marcă', 'Honor');
  change('Model', 'Honor 8');
  change('Stare', 'Bună');
  change('4G', 'true');
  change('5G', 'false');
  change('Zile', '0');
  change('RAM', '4');
  change('Sistem de operare', 'Android');
  fireEvent.click(screen.getByText('Scor AI pentru dispozitiv'));
  fireEvent.click(screen.getByText('Calculează reperul AI'));
  expect(await screen.findByText(/normalizată.*4,25/)).toBeVisible();
  expect(listingsApi.estimateHandheld).toHaveBeenCalledWith(expect.objectContaining({
    deviceBrand: 'Honor', os: 'Android', ramGb: 4, supports4g: true, supports5g: false, daysUsed: 0,
  }));
  change('Titlu', 'Telefon');
  change('Descriere', 'Fără urme');
  change('Preț (RON)', '400');
  tradingApi.preview.mockResolvedValue({ amount: 375, currency: 'RON', sellerCount: 6, basis: 'ASKING' });
  fireEvent.click(screen.getByText('Calculează din date locale'));
  expect(await screen.findByText('Folosește reperul local')).toBeVisible();
  expect(tradingApi.preview).toHaveBeenCalledWith({ title: 'Telefon', listingType: 'FIXED_PRICE', draft: {
    categoryId: 22, currency: 'RON', attributes: expect.objectContaining({ ram_gb: 4, supports_5g: false, days_used: 0 }),
  } });
  expect(screen.getByLabelText('Preț (RON)')).toHaveValue(400);
  fireEvent.click(screen.getByText('Folosește reperul local'));
  expect(screen.getByLabelText('Preț (RON)')).toHaveValue(375);
  fireEvent.click(screen.getByRole('button', { name: 'Publică anunțul' }));
  await waitFor(() => expect(listingsApi.create).toHaveBeenCalledWith(expect.objectContaining({
    categoryId: 22, price: 375, attributes: {
      brand: 'Honor', model: 'Honor 8', item_condition: 'Bună', ram_gb: 4, supports_4g: true,
      supports_5g: false, os: 'Android', days_used: 0,
    },
  })));
});

it('reuses saved laptop fields without asking for them twice and dismisses stale results', async () => {
  listingsApi.estimateLaptop.mockResolvedValue({ estimatedListedPrice: 900 });
  render(<MemoryRouter><ListingForm existing={{ categoryId: 23, id: 9, price: 2400, currency: 'RON', title: 'Laptop',
    attributes: { brand: 'Lenovo', item_condition: 'Bună', model: 'IdeaPad', cpu: 'Intel Core i7',
      ram_gb: 16, storage_gb: 512, touchscreen: false, screen_inches: 15.6 } }} /></MemoryRouter>);
  fireEvent.click(await screen.findByText('Reper AI pentru laptopuri recondiționate'));
  fireEvent.click(screen.getByText('Calculează reperul AI'));
  expect(await screen.findByText(/900.*neconfirmată/)).toBeVisible();
  expect(listingsApi.estimateLaptop).toHaveBeenCalledWith(expect.objectContaining({
    brand: 'Lenovo', model: 'IdeaPad', cpu: 'Intel Core i7', ramGb: 16, storageGb: 512, screenInches: 15.6, touchscreen: false,
  }));
  change('RAM', '32');
  expect(screen.queryByText(/900.*neconfirmată/)).not.toBeInTheDocument();
  expect(screen.getByLabelText('Preț (RON)')).toHaveValue(2400);
});
