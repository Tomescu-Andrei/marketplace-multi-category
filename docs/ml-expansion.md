# Deployed PC model update

The [July 2025 PCPartPicker snapshot](pc-parts.md) contains historical
catalog prices in USD. The PC estimator displays a dated ECB conversion
in RON alongside the USD benchmark. A local resale amount requires separate
evidence from the marketplace. None of the scores below measure performance
on Romanian sales.

## What changed

Each row uses the same held-out configurations and supported observations
as its comparison model. For HDDs the baseline is the training median.
Model selection used the existing snapshot, so these results remain
exploratory until evaluated on independently collected data.

| Category | Active model | Scored | Previous MAE (USD) | MAE (USD) | RMSE (USD) | R² |
|---|---|---:|---:|---:|---:|---:|
| RAM | XGBoost | 540 | 50.12 | 39.96 | 92.20 | 0.914 |
| Processors | Ridge with model name | 112 | 129.97 | 109.14 | 205.11 | 0.450 |
| SSDs | Ridge with model name | 286 | 110.39 | 96.10 | 387.40 | 0.391 |
| HDDs | Ridge | 139 | 92.26 | 41.47 | 76.49 | 0.674 |

* **RAM.** Alongside the [initial grouped experiment](pc-parts.md#xgboost-and-java-inference),
  five validation folds now keep each RAM brand together. On 2,361 supported
  training rows, XGBoost reduced validation MAE from 58.06 to 51.79 USD.
  The deployed model uses the original 150 trees, one-hot encoding, log
  transforms and calibrated interval factor. The Java evaluator runs the
  splits in single precision. For explanations, all 32 coalitions of the
  five input attributes are evaluated against the most frequent complete
  training configuration (Corsair DDR5, 6000 MT/s, 2 × 16 GB). Each feature's
  multiplier is the exponential of its exact Shapley value in log space.
  This is relative to that one reference. Hybrid configurations can be rare.
* **CPUs and SSDs.** The Ridge model learns additional coefficients for
  model-name words and consecutive pairs appearing in at least two training
  documents. The brand prefix is removed before tokenization. Each term
  contributes at most once. Training-only vocabularies and the original
  configuration groups prevent tuning on held-out text. Five-fold MAE fell
  from 105.03 to 96.41 USD for CPUs and from 67.66 to 59.59 for SSDs.
  The SSD RMSE remains high. Use particular caution with expensive drives.
* **HDDs.** Numeric positive spindle speeds distinguish mechanical drives
  from SSDs in the shared storage source. The features are brand, capacity,
  interface, physical format and RPM. Of 697 complete priced observations,
  557 went into training and 140 into testing. One test configuration was
  unsupported. CatBoost achieved the lowest validation MAE (48.22 USD).
  Ridge (49.71) provides a compact model with direct feature contributions
  supported by the Java runtime. The catalog adds 569 distinct HDD variants.
* **Intervals.** As in the original study, the factor for each model comes
  from the 80th percentile of training-only out-of-fold absolute log errors.
  Held-out coverage was 82.4% for RAM, 79.5% for CPUs, 82.5% for SSDs and
  79.1% for HDDs.

## Dashboard and verification

The [dashboard export](../research/export_evaluation.py) combines held-out
scores, baselines, units, model versions and measured warm Java p95 values.
The [new report](../research/pc-expansion.json) includes permutation importance
for all seven active PC models. For each attribute, the experiment shuffles
its input columns as a block among supported test rows ten times and records
the mean increase in MAE in USD (seed 42). This measures sensitivity. Shuffles
can break correlations and create unrealistic combinations. Prices in
different currencies or normalized units should be compared only within
their own evaluation group.

The [Java benchmark](../research/pc-expansion-latency.json) checked predictions
and reconstructed explanations against Python for all 1,738 supported
held-out rows. The maximum absolute prediction difference was below
2.28 × 10⁻¹² USD. Each timing is the median across three JVM processes
with 10,000 warm-up calls and 30,000 measured core predictions per run.
Warm p95 was 0.8–7.5 microseconds on the test machine. This excludes the
explanation, database access and HTTP. Production traffic may differ.

## Reproduce

Use the six pinned JSON inputs and Python versions in [the original
experiment](pc-parts.md#reproduce-from-the-repository-root). Run the backend
tests under JDK 21, then from the repository root in PowerShell run

```powershell
python -B research/export_pc_catalog.py research/prepared
$report = [xml](Get-Content -Raw backend/target/surefire-reports/TEST-com.marketplace.PcPartModelsTests.xml)
$cp = ($report.testsuite.properties.property | Where-Object name -eq 'java.class.path').value
$dir = '.verification/pc-expanded'
New-Item -ItemType Directory -Force $dir | Out-Null
& "$env:JAVA_HOME/bin/javac.exe" -encoding UTF-8 -proc:none -d $dir -cp $cp backend/src/main/java/com/marketplace/model/PcPartModels.java backend/src/main/java/com/marketplace/model/RamPriceModel.java research/BenchmarkPcParts.java
if ($LASTEXITCODE -ne 0) { throw "Compilation failed" }
python -B research/expand_pc_models.py --classpath "$dir;backend/src/main/resources;$cp"
if ($LASTEXITCODE -ne 0) { throw "Model evaluation failed" }
python -B research/export_evaluation.py
```

Omitting `--classpath` regenerates the fitted models and offline scores
without changing the stored timing report. Re-run the Java benchmark
whenever the model code or artifacts change.
