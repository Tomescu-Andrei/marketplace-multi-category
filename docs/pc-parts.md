# PC hardware price benchmarks

The [PC Part Dataset](https://github.com/docyx/pc-part-dataset/tree/c52a04ca9465c83997ed335f7767b09a2005dd26)
contains PCPartPicker catalog observations. The project dates the snapshot to
July 2025 and documents [prices in USD](https://github.com/docyx/pc-part-dataset/blob/main/API.md).
The six JSON files were downloaded on 27 December 2026. Raw files stay outside Git.
The [experiment report](../research/pc-parts-experiment.json) records the source
revision, file hashes, row counts, library versions and numerical examples.

## Reproduce from the repository root

Use Python 3.11 with NumPy 2.4.2 and scikit-learn 1.8.0. The comparison also
requires XGBoost 3.1.3 and CatBoost 1.2.10.

```powershell
$revision = 'c52a04ca9465c83997ed335f7767b09a2005dd26'
New-Item -ItemType Directory -Force research/prepared
foreach ($part in 'video-card', 'monitor', 'memory', 'cpu', 'motherboard', 'internal-hard-drive') {
    Invoke-WebRequest "https://raw.githubusercontent.com/docyx/pc-part-dataset/$revision/data/json/$part.json" -OutFile "research/prepared/$part.json"
}
python research/train_pc_parts.py research/prepared
python research/compare_pc_parts.py research/prepared
python research/export_pc_catalog.py research/prepared
mvn -f backend/pom.xml test
```

The script fits one Ridge regression per category with a fixed penalty of 1.
It drops rows with missing or nonpositive prices and incomplete features.
The first token of the catalog name approximates the brand. For SSDs, the script
preserves Western Digital, Silicon Power and SK hynix as multi-word brands.
Other multi-word brands can lose information.

| Category | Inputs in addition to brand |
|---|---|
| Plăci video | GPU chipset and memory size as one label, e.g. RX 9060 XT 16 GB |
| Monitoare | Screen diagonal in inches, horizontal and vertical pixels, refresh rate in Hz, panel type |
| Memorie RAM | DDR generation, number of modules, GB per module, transfer rate in MT/s |
| Procesoare | Microarchitecture, core count, base clock in GHz, TDP in watts |
| Plăci de bază | Socket, chipset, form factor, memory slot count, maximum RAM in GB |
| SSD-uri | Capacity in GB, drive format, interface |

The motherboard file lacks a chipset column. The training script extracts
recognizable chipset codes from names and excludes 89 of the 951 priced rows
without a match. This heuristic may misclassify vendor model codes. The storage
file mixes drive types. Filtering for `type == "SSD"` removes 1,784 other drives
before the price filter. The remaining 1,398 priced SSDs include SATA and PCIe
drives. A numeric format such as 2.5 inches becomes the text label `2.5`.

For the three new categories, the listing also requires `part_model`. This name
distinguishes local offers sharing the same specs. The catalog regression ignores
the exact name, so two models with the same brand and inputs receive the same
prediction. The source does not include SSD write history or remaining health.

The lowest 20% of unique input configurations by SHA-256 of their lowercased,
key-sorted JSON form the holdout. Prices and price-derived fields such as
`price_per_gb` never enter the inputs. Training rows determine one-hot labels,
numeric ranges and the means and standard deviations of log inputs. The target
is log price. Exponentiating gives the USD prediction. An unknown brand contributes
zero adjustment except on processors. All other categorical labels must be known
and numeric inputs must fall within training ranges. Three pairs must also have
appeared together during training, where applicable — CPU brand and architecture,
motherboard socket and chipset, SSD format and interface. An unseen pair suppresses
the catalog estimate while local comparisons remain available. These checks cover
the training data only and cannot establish hardware compatibility.

The exported [JSON](../backend/src/main/resources/valuation/pc-parts-v1.json)
keeps the coefficients and preprocessing together. The Java evaluator runs in
Spring Boot using Jackson, following the laptop model's approach. With a linear
model this avoids a separate inference runtime. `PcPartModelsTests` checks one
held-out prediction per category against Python within 1e-8 USD before rounding.

## Results on supported held-out rows

Both estimators use the same test rows. The baseline always predicts the
training median. Errors are in USD.

| Category | Train | Scored | Unsupported | Baseline MAE | Ridge MAE | Ridge RMSE | Ridge R² |
|---|---:|---:|---:|---:|---:|---:|---:|
| Plăci video | 1,009 | 231 | 35 | 391.41 | 133.03 | 238.01 | 0.851 |
| Monitoare | 1,039 | 235 | 1 | 247.57 | 151.32 | 321.10 | 0.471 |
| Memorie RAM | 2,367 | 540 | 0 | 136.50 | 50.12 | 105.56 | 0.887 |
| Procesoare | 434 | 112 | 1 | 169.56 | 129.97 | 236.13 | 0.272 |
| Plăci de bază | 660 | 195 | 7 | 108.22 | 73.42 | 113.75 | 0.510 |
| SSD-uri | 1,112 | 286 | 0 | 177.76 | 110.39 | 388.91 | 0.386 |

These metrics measure performance on the historical catalog. The data lack
wear grades and completed Romanian sales. The UI therefore shows a separate
local median in the listing currency when at least three other matching offers
exist. Sellers may contribute multiple offers. Neither measure has been evaluated
against realized local sale prices.

## Comparing algorithms

The [comparison report](../research/pc-parts-comparison.json) records validation
and test MAE, RMSE and R². Five GroupKFold splits of the original training rows
keep each configuration in one fold. Every fold fits its own encoding, numeric
ranges and supported pairs. All four models learn log prices on the same features
and are scored on the same supported rows in USD. The selection rule uses pooled
out-of-fold MAE. The original holdout was already evaluated for Ridge, so these
comparisons are exploratory.

| Category | Ridge MAE | Forest MAE | XGBoost MAE | CatBoost MAE | Lowest validation MAE | Ridge interval coverage |
|---|---:|---:|---:|---:|---|---:|
| Plăci video | 133.03 | 147.98 | 231.80 | 276.55 | Random Forest | 87.9% |
| Monitoare | 151.32 | 149.43 | 141.00 | 141.80 | XGBoost | 83.0% |
| Memorie RAM | 50.12 | 40.57 | 39.96 | 44.03 | XGBoost | 80.6% |
| Procesoare | 129.97 | 127.26 | 124.96 | 127.97 | Ridge | 72.3% |
| Plăci de bază | 73.42 | 71.10 | 80.36 | 112.17 | Ridge | 74.4% |
| SSD-uri | 110.39 | 123.65 | 116.95 | 116.48 | XGBoost | 76.6% |

The four error columns and coverage refer to the holdout. Only monitors and RAM
have a new validation winner that also reduced holdout MAE. Spring Boot continues
to use the verified Ridge artifacts. The tree models are research candidates
pending export, Java parity tests and independent evaluation.

## Explaining a catalog prediction

Both PC valuation endpoints return `baseUsd` and a list of `factors` with
the attribute code, label, value and multiplier. Ridge predicts log price.
Exponentiating its intercept gives the base and exponentiating each additive
term gives a multiplier. Their product with the base reproduces the unrounded
USD prediction. An unseen brand has no adjustment. Unsupported configurations
return a null base and an empty list. These are fitted associations, independent
of the local price comparison. The inference benchmark times the core prediction
without building the explanation or fetching comparables.

## How to read the intervals

For each category, take the 80th percentile of the absolute out-of-fold log
errors for Ridge and exponentiate it to obtain a factor. Divide and multiply the
catalog estimate by that factor to form an empirical interval. Actual coverage
varies as shown above. The backend converts the estimate and endpoints with
5.0690 RON / 1.1726 USD using the [ECB rates of 23 July 2025](https://eur-lex.europa.eu/eli/C/2025/3656/oj/eng/pdf).
The result describes historical catalog uncertainty. It does not estimate
depreciation or today's Romanian resale value.

The local interval uses the 25th and 75th percentiles with linear interpolation
on the three to five most recent matching fixed-price offers. Only this interval
drives the asking-price comparison. With `age_months` present the query requires a
declared age within six months. Otherwise it includes all ages. Each reference
group also needs three offers. The condition comparison uses “Ca nouă” for
items in other conditions and “Bună” for like-new items. The older group has
the same condition and declared ages 7 to 17 months higher. The groups describe
differences in asking prices. Small samples and repeated sellers limit conclusions
about the effect of age and condition. Declared age is recorded at listing time.

## Specification lookup

The [catalog exporter](../research/export_pc_catalog.py) checks the source hashes,
deduplicates product name and specification combinations and omits prices. The
compressed catalog contains 7,271 variants from the same data snapshot. Keep the
[MIT notice](../backend/src/main/resources/valuation/pc-catalog-LICENSE.txt)
with this derivative. Search works offline. Selecting a variant changes only
technical fields. A catalog entry can lie outside the trained model's coverage.
