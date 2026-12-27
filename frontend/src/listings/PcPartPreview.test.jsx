import { fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import { listingsApi } from '../auth/api.js';
import { ListingForm } from './Listings.jsx';

vi.mock('../auth/AuthContext.jsx', () => ({ useAuth: () => ({ user: { id: 1 } }) }));
vi.mock('../auth/api.js', async original => ({
  ...await original(),
  listingsApi: { categories: vi.fn(), category: vi.fn(), lookupPcPart: vi.fn(), previewPcPart: vi.fn(), create: vi.fn() },
}));

it('fills an editable draft, keeps age and condition and compares only with local prices', async () => {
  const user = userEvent.setup();
  const specs = { brand: 'AMD', part_model: 'Ryzen 7 7800X3D', microarchitecture: 'Zen 4',
    core_count: 8, base_clock_ghz: 4.2, tdp_w: 120 };
  const fields = { ...specs, part_condition: 'Bună', age_months: 0 };
  const category = { id: 7, slug: 'processors', name: 'Procesoare', attributes:
    Object.entries(fields).map(([code, value]) => ({ code, name: code, required: code !== 'age_months',
      dataType: typeof value === 'string' ? 'TEXT' : 'NUMBER' })) };
  listingsApi.categories.mockResolvedValue([category]);
  listingsApi.category.mockResolvedValue(category);
  listingsApi.lookupPcPart.mockResolvedValue([{ name: 'AMD Ryzen 7 7800X3D', attributes: specs }]);
  listingsApi.previewPcPart.mockResolvedValue({ localMedian: 850, localLow: 800, localHigh: 900,
    otherCondition: { condition: 'Ca nouă', median: 950, comparableCount: 4 },
    older: { ageMonths: 12, median: 700, comparableCount: 3 },
    currency: 'RON', comparableCount: 3, catalogUsd: 290.51, catalogRon: 1255.84,
    baseUsd: 145.255, factors: [{ code: 'core_count', label: 'Nuclee', value: '8', multiplier: 2 }],
    catalogLowRon: 610, catalogHighRon: 2581, exchangeRateDate: '2025-07-23' });
  render(<MemoryRouter><ListingForm /></MemoryRouter>);
  await user.selectOptions(await screen.findByLabelText('Categorie'), '7');
  await user.selectOptions(await screen.findByLabelText('part_condition'), 'Bună');
  fireEvent.change(screen.getByLabelText('age_months'), { target: { value: '0' } });
  const price = screen.getByLabelText('Preț (RON)');
  fireEvent.change(price, { target: { value: '1000' } });
  await user.type(screen.getByLabelText('Caută modelul în catalog'), '7800x3d{Enter}');
  await user.click(await screen.findByRole('button', { name: /AMD Ryzen 7/ }));
  expect(screen.getByLabelText('base_clock_ghz')).toHaveValue(4.2);
  await user.click(screen.getByRole('button', { name: 'Estimează înainte de publicare' }));
  expect(listingsApi.previewPcPart).toHaveBeenCalledWith({ categoryId: 7, currency: 'RON', attributes: fields });
  expect(await screen.findByText(/peste intervalul local/)).toBeVisible();
  expect(screen.getByText(/În starea „Ca nouă”/)).toHaveTextContent('950,00 RON');
  expect(screen.getByText(/vechime de 12 luni/)).toHaveTextContent('700,00 RON');
  expect(screen.getByText(/curs BCE din 23.07.2025/)).toBeVisible();
  await user.click(screen.getByText('Cum s-a calculat reperul AI?'));
  expect(screen.getByText('Nuclee · 8')).toBeVisible();
  expect(screen.getByText('× 2,000')).toBeVisible();
  expect(price).toHaveValue(1000);
  fireEvent.change(price, { target: { value: '750' } });
  expect(screen.getByText(/sub intervalul local/)).toBeVisible();
  await user.click(screen.getByRole('button', { name: 'Folosește prețul median' }));
  expect(price).toHaveValue(850);
  expect(screen.getByText(/în intervalul local/)).toBeVisible();
  fireEvent.change(screen.getByLabelText('core_count'), { target: { value: '6' } });
  expect(screen.queryByText(/intervalul local/)).not.toBeInTheDocument();
  expect(listingsApi.create).not.toHaveBeenCalled();
});
