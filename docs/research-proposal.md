# Research proposal: second-hand price estimation

Research Industry Projects — M1 proposal, 1 November 2026.

**Status:** Stage 2 audited the CSV obtained from the [Hugging Face mirror](https://huggingface.co/datasets/jason1966/ahsan81_used-handheld-device-data/tree/7de002c64aa8ee46487e6e4502cf23b044fe75ee) on 7 December 2026. The [audit](../research/handheld-audit.json) records 3,454 rows, 15 columns, zero identical data lines and a complete numeric target. Six device attributes have missing values, most often rear camera resolution (179 rows). The data support a historical normalized-price experiment covering release years 2013 through 2020. Currency conversion and the original license remain unverified.

## Objective and questions

Investigate whether product attributes can improve second-hand price estimates
over a simple market baseline, while keeping inference practical inside the
Spring Boot backend.

The initial experimental category is used/refurbished phones and tablets. A
candidate public dataset with device specifications and a used-price target is
available for this family; the earlier laptop idea is dropped because the
candidate laptop datasets found so far mostly describe new retail products.

Questions:

1. How much do device specifications improve MAE and RMSE relative to a training-set median target?
2. Does the normalized new-device price improve estimates beyond device specifications alone?
3. How much do accuracy, model size and latency change when the selected model is exported for Java inference?

Success means a reproducible, leakage-controlled comparison and a documented
integration feasibility result. Improvement over the baseline is a hypothesis,
not a guaranteed outcome. If a model fails to improve, that result will be reported.

## Stage 1 decision: source, target and inputs (4 December 2026)

**Selected candidate source:** [Used Phones & Tablets Pricing Dataset](https://www.kaggle.com/datasets/ahsan81/used-handheld-device-data),
owner Ahsan Raza, Kaggle version 2. Indexed dataset metadata records an update on
7 January 2023 and a CC0 Public Domain license. The dataset description says it
covers used/refurbished handheld devices; the associated project documentation
states that the observations were collected in 2021. The published CSV has 3,454
rows and 15 columns (14 candidate inputs plus the target).

The Kaggle page itself does not expose readable detail in the current research
browser. The license and version are therefore a **provisional source decision**:
before downloading or redistributing any copy in Stage 2, save the Kaggle page's
license/version details and the download date. Do not rely on a separately
uploaded mirror as the license grant.

**eBay API:** use the Browse API, if the existing developer account has the
required keyset/access, as a supplementary snapshot of active listings. It can
provide asking prices and listing details such as condition and item aspects;
record the marketplace, query, filters and collection date. Treat these records
as current asking-price context only, not as completed-sale labels for training.
The Marketplace Insights API is described by eBay as restricted and unavailable
to new users, so do not depend on sold-price history being accessible. Check the
current API license and data-retention rules before storing or reusing API data.
A Sandbox smoke test on 4 December 2026 successfully minted an application token
and returned two mock `USED` results for an iPhone query (EUR 271.99 and 265.00).
This verifies the request flow and condition filter only; it is not market data,
and Production access has not been tested.

**Prediction target:** `normalized_used_price`, the dataset's used/refurbished
device price field. Supporting project documentation describes prices in euros,
but the dataset calls the values normalized and does not clearly document the
normalization formula or whether each label is an asking price or completed sale
price. Until those points are verified, treat the target as the dataset's
normalized benchmark, not a transaction-price estimate or a current Romanian
market quote. Report errors in the original target scale; only convert back to
euros if Stage 2 verifies the transform and currency.

**Candidate inputs:** `device_brand`, `os`, `screen_size`, `4g`, `5g`,
`rear_camera_mp`, `front_camera_mp`, `internal_memory`, `ram`, `battery`, `weight`,
`release_year`, `days_used` and `normalized_new_price`. The dataset has no listing
title, description, seller, observation timestamp, exact model name, condition
grade or battery-health field. Text modeling is removed from this study. Compare
models with and without `normalized_new_price`, since that feature may not always
be available in a real listing.

This changes the study from the broader marketplace hypothesis to a reproducible
single-category benchmark on historical used/refurbished devices. Generalization
to current prices, Romanian listings, or realized transaction prices will not be
claimed without additional data.

## Data acquisition and target

Before downloading, record the Kaggle version, visible license, download date and
the downloaded file's checksum. Confirm that the original Kaggle page still states
CC0; the indexed metadata is a provisional license reference, not a substitute for
the source page. For eBay, first verify which keyset/environment and marketplace
the existing account can access. Any eBay snapshot remains separate from the
training labels unless its provenance and permitted use support that role.
External product APIs may enrich specifications but must not be treated as
second-hand transaction labels. The CSV was acquired from the mirror identified above.

For the selected dataset, use the CSV row position only as a temporary audit
identifier, the 14 candidate inputs and the target. Record each field's original
name, units, missing rate and any normalization. The source has no listing ID,
seller, title, observation date or condition grade; do not invent these fields.

The selected source does not identify whether labels are asking prices or
completed-sale prices. Keep the target wording as *normalized used/refurbished
price benchmark* unless its provenance is verified. Do not describe the output as
realized sale value or a guaranteed fair price. If this ambiguity cannot be
resolved, report it as a dataset limitation and do not claim transaction-price
prediction.

Use one currency and geographic market initially. Cross-currency data should be
excluded until a dated conversion policy is defined. Remove direct identifiers
and contact information from features and retained text. Keep raw data outside
Git unless redistribution is explicitly permitted.

## Preparation and leakage controls

Stage 3 is complete. Run `python research/prepare_handheld.py FILE` from the
repository root to reproduce the split from the audited CSV or ZIP. The script
writes a row/group manifest and raw and imputed partitions to `research/prepared/`.
The 2,763 training rows and 691 test rows share zero configuration groups.
Use the raw training partition and its manifest groups for cross-validation so
each fold learns its own preprocessing. The imputed partitions use medians
computed on the full training partition for the final fit and held-out evaluation.
See the [preparation report](../research/handheld-preparation.json).

1. Audit exact duplicates and repeated device configurations using a normalized
   fingerprint of brand, OS, release year and hardware attributes. The dataset has
   no item or model identifier, so document the limits of this grouping.
2. Reject invalid/nonpositive labels using documented rules fixed before evaluation.
   Record outlier handling; do not drop expensive held-out items merely because
   they produce large errors.
3. If reliable observation times exist, reserve the latest approximately 20% as
   the final test set. Remove cross-boundary duplicate-item groups from training.
   Use rolling validation on earlier data; fit no preprocessing on future rows.
4. The candidate has no observation dates, item IDs or seller IDs. Use a
   reproducible group-based 80/20 split by the device-configuration fingerprint.
   Tune on grouped cross-validation within the training portion and report that
   temporal and unseen-seller generalization cannot be evaluated.
5. Fit imputation, categorical vocabularies and scaling on training folds only,
   using a scikit-learn Pipeline. Keep the final test set untouched until model
   selection is complete.

Record the split manifest, random seed, software versions and dataset checksum.
If seller grouping cannot be supported, state that limitation and avoid claiming
generalization to unseen sellers. For temporal evaluation, report seller overlap.

## Candidate experiments

| Experiment | Inputs | Purpose |
|---|---|---|
| Training median | Training price distribution only | Required naive baseline |
| Ridge regression | Device specifications, excluding normalized new-device price | Interpretable model and no-reference-price baseline |
| Ridge with new price | Same specifications plus normalized new-device price | Measures value of the reference new price |
| Random forest regression | Both input variants above | Nonlinear comparison and feature ablation |

Use the same split and target for every candidate. Tune a small, recorded search
space within training validation. The supplied target may already be normalized
or log-transformed; verify this before applying any further transformation. If its
currency and transform are verified, also invert predictions to report errors in
euros. Check Java export feasibility early for each candidate.

## Evaluation

### Stage 4 experiment

Run `python research/compare_handheld.py` after preparing the CSV. This run uses
NumPy implementations of Ridge and bootstrap regression forests. Five disjoint
folds of shuffled configuration groups (seed 42) generate one validation
prediction per training row. Each fold fits numeric medians, standardization
and categorical vocabularies from its training rows. Unknown categories get
all-zero indicators. Each candidate uses the same folds.

The Ridge grid uses penalties 1 and 10. Forests use 64 trees, maximum depths
6 and 10, a minimum of four rows per leaf and a random third of the columns
at each split. Both grids include variants with and without the reference new
price. The selection metric is pooled validation MAE. The selected model is
refit on the full training partition and compared with its training-median
baseline on the final test partition. The [experiment report](../research/handheld-experiments.json)
contains the validation grid, held-out metrics and grouped uncertainty estimates.

Report MAE and RMSE on the documented target scale and R-squared on the same held-out
rows. If the source's currency and target transformation are verified, also report
MAE/RMSE in euros after inverse transformation.
MAE is the primary selection metric on validation; RMSE highlights large errors.
Report sample counts, target distribution and baseline comparison alongside scores.
R-squared may be negative and should not be silently clipped. If the target variance is
zero or a slice is too small, report the metric as undefined rather than misleading.

Analyze residuals by target band, brand, device age and missingness where sample
sizes permit. Use paired, group-aware bootstrap intervals for MAE differences
when enough independent groups exist; otherwise report the uncertainty limitation.
Avoid repeated tuning against the held-out test results.

## Java integration feasibility

Stage 5 exported the 64-tree NumPy forest as a versioned TSV model resource
(`backend/src/main/resources/valuation/handheld-v1.tsv`, 772,180 bytes,
SHA-256 `0266f55e17ac59e1433756cc86152eb61c513a02eb5413c8b73d5f6e133754b2`).
The resource stores ordered feature encodings, training medians, means, scales,
split thresholds and leaf values. The Java 21 evaluator reads this format
directly. Its output unit is the dataset's normalized used price.

Reproduce from the repository root with Python/NumPy and JDK 21:

```powershell
python research/export_handheld.py
javac --release 21 -d backend/target/valuation-parity backend/src/main/java/com/marketplace/model/HandheldPriceModel.java research/VerifyHandheld.java
java -cp backend/target/valuation-parity VerifyHandheld backend/src/main/resources/valuation/handheld-v1.tsv research/prepared/parity.tsv
```

The export reproduced the stage 4 held-out scores. Java matched Python on all
691 test rows and two additional cases covering missing numeric inputs, unknown
categories and zero values. Maximum absolute difference was 0.0.

Prefer ONNX export where the chosen model and preprocessing operators are supported.
Verify converter/runtime compatibility for the actual pipeline before choosing it.
Package the feature order, dtypes, categories, missing-value rules, units and
target transformation with the model.

Compare Python and Java predictions on a frozen set of representative inputs,
including missing values, unknown categories and boundary values. Establish a
numerical tolerance before this comparison (initial proposal: relative 1e-4 plus
absolute 1e-6 in model-output units). Report observed deviations, model size, cold-start
time and warmed-up median/p95 latency on named hardware. Numerical tolerance is
separate from prediction accuracy against real prices.

If the best model cannot be exported reliably, compare the strongest compatible
candidate and document the accuracy trade-off. Do not introduce a FastAPI service.
No inference endpoint is implemented during M1.

## Deliverables and schedule

- M1: proposal, target definition, data requirements and reproducible evaluation plan.
- M4 Stage 1: provisional source, target and input decision (documented above).
- M4: data preparation, versioned experiment settings, validation/test results,
  error analysis, exported model and Python/Java equivalence evidence.
- M5: integration evaluation and limitations in the final report.

Planned research folders: `research/datasets/`, `research/notebooks/` and
`research/experiments/`. Create executable research code when data work begins;
this proposal does not require empty placeholder notebooks or fabricated datasets.

## Risks and limits

Data access or license restrictions may require changing the source or product
family. Asking prices can differ from transaction prices. Missing condition data,
selection bias, geographic scope and changing markets limit generalization.
Sparse categories and unsupported export operators may reduce usable scope.
Document these outcomes rather than extending M1 into premature model development.

Method references: [scikit-learn regression metrics](https://scikit-learn.org/stable/modules/model_evaluation.html#regression-metrics),
[scikit-learn data leakage guidance](https://scikit-learn.org/stable/common_pitfalls.html#data-leakage),
and [ONNX Runtime Java](https://onnxruntime.ai/docs/get-started/with-java.html).
