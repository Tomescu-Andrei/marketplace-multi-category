# Java inference latency for handhelds and laptops

These measurements cover the Java service's preprocessing, model prediction
and result construction. They exclude request parsing, HTTP, database access,
the Spring application startup and concurrent traffic. They are single-thread
latencies on this machine, not endpoint timings or a throughput estimate.
See [PC measurements](pc-parts.md#xgboost-and-java-inference) for the separate
Ridge and XGBoost experiment.

| Device | Service initialization (ms) | First prediction (ms) | Warm median (µs) | Warm p95 (µs) | p95 range across runs (µs) |
|---|---:|---:|---:|---:|---:|
| Phone / tablet | 131.20 | 4.469 | 4.5 | 10.0 | 8.1–12.1 |
| Laptop | 221.48 | 2.150 | 0.6 | 0.8 | 0.8–1.1 |

Each point estimate is the median of three independent JVM runs on Windows
with an AMD Ryzen 7 6800HS and JDK 21.0.11+10-LTS. The
[benchmark](../research/BenchmarkDevices.java) constructs Jackson and the input
records before timing service initialization, which includes loading the model
and binding the prediction function. It times the first prediction separately,
warms up with 10,000 calls and records 30,000 individual calls using
`System.nanoTime()`. The p95 is the nearest-rank 95th percentile.
Timing includes timer overhead, which matters for sub-microsecond results.

The benchmark cycles through 64 synthetic handheld inputs with varying usage
and missing values, or eight laptop combinations. It checks the first output
and accumulates predictions into a checksum. The input mix is intentionally
small and does not model production traffic.

## Reproduce

From the repository root, run `mvn -f backend/pom.xml test` with Docker
available and set `JAVA_HOME` to JDK 21. In PowerShell, reuse Maven's test
classpath to compile the benchmark outside the application artifact.

```powershell
$report = [xml](Get-Content -Raw backend/target/surefire-reports/TEST-com.marketplace.HandheldValuationTests.xml)
$cp = ($report.testsuite.properties.property | Where-Object name -eq 'java.class.path').value
& "$env:JAVA_HOME\bin\javac.exe" -proc:none -d backend/target -cp $cp research/BenchmarkDevices.java
if ($LASTEXITCODE -ne 0) { exit 1 }
foreach ($model in 'handheld','laptop') {
    foreach ($run in 1..3) {
        & "$env:JAVA_HOME\bin\java.exe" -cp "backend/target;$cp" BenchmarkDevices $model
        if ($LASTEXITCODE -ne 0) { exit 1 }
    }
}
```
