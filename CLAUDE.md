# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

### Java app (`app/`)

```bash
# Start local DB (required before running the app or integration tests)
docker compose up -d db

# Unit tests only (fast, no Docker required)
cd app && mvn test

# Unit + integration tests (Testcontainers spins up PostgreSQL automatically)
cd app && mvn verify

# Run a single test class
cd app && mvn test -Dtest=ForecastServiceTest
cd app && mvn verify -Dit.test=EndToEndIT   # for *IT.java integration tests

# Run the app locally
cd app && mvn spring-boot:run   # http://localhost:8080
```

### Python ML (`ml/`)

```bash
cd ml

# Install dependencies
pip install -r requirements.txt

# Run tests
python -m pytest -q

# Full ML workflow (order matters)
python -m forecast_ml.cli fetch    # download raw data to ml/data/raw/
python -m forecast_ml.cli build    # build ml/data/dataset.csv
python -m forecast_ml.cli report   # evaluate and write docs/evaluation/report.md
python -m forecast_ml.cli export   # train final model → app/src/main/resources/model/model.json
                                   # and app/src/test/resources/parity/vectors.json
python -m forecast_ml.cli readme   # update README accuracy table from metrics.json
```

## Architecture

### Python trains, Java infers — parity is a contract

The model is a Ridge regression trained in Python (`ml/forecast_ml/model.py`). `python -m forecast_ml.cli export` writes the coefficients to `app/src/main/resources/model/model.json` and also writes `app/src/test/resources/parity/vectors.json` — a set of test vectors with expected features and predictions.

`FeatureBuilderParityTest.java` loads those vectors and asserts that `FeatureBuilder.java` produces **identical** features and predictions to the Python side. Any change to `features.py` or `FeatureBuilder.java` must be kept in sync, and you must re-run `export` to regenerate `vectors.json`.

### Cutoff rule: D-1 12:00

The model predicts tomorrow's 48 demand slots (30 min each) using only information available at D-1 12:00:
- `lag2`: actual demand from D-2 (same slot)
- `lag7`: actual demand from D-7 (same slot, same weekday)
- `temp_c`: 48-hour-ahead weather forecast for D (from Open-Meteo)
- `is_holiday`: whether D is a Japanese holiday

This rule applies equally to training, evaluation, and production — there is no train/serve skew.

### No internal scheduler — jobs are triggered externally

The free Render server sleeps after 15 min of inactivity, so `DailyJobService` has no `@Scheduled` annotation. GitHub Actions calls the admin API (`POST /api/v1/admin/jobs/daily`) after waking the server (`ops/wake.sh`). The job runs: ingest → forecast for D+1. It is idempotent (upsert) so re-runs are safe.

### TimeSeriesSource — Strategy pattern for data sources

`IngestionService` only knows `TimeSeriesSource`. Adding a new data source means implementing that interface and registering a Spring Bean — no changes to `IngestionService` needed. Current implementations: `TepcoMonthlyZipSource` (actual demand), `TepcoNextDayForecastSource` (TEPCO's published forecast), `OpenMeteoTemperatureSource` (weather).

### Test split

- `*Test.java` — unit tests, run with `mvn test`
- `*IT.java` — integration tests using Testcontainers (real PostgreSQL), run with `mvn verify` via maven-failsafe-plugin

### Security

The admin API is protected by API key authentication (`ApiKeyAuthenticationFilter`). The key is never stored in plain text — only its SHA-256 hash is set via the env var `APP_SECURITY_ADMIN_KEY_SHA256`. All admin operations are logged via AOP (`@Audited` / `AuditAspect`). Request IDs flow through access logs, app logs, and job records for tracing.

### Environment variables

| Variable | Default | Purpose |
|---|---|---|
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/power` | DB connection |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | `power` / `power` | DB credentials |
| `APP_SECURITY_ADMIN_KEY_SHA256` | (empty = admin API disabled) | SHA-256 of admin API key |
| `PORT` | `8080` | HTTP port |

## 作業方針

- 回答と説明は日本語で行う
- コードを変更したら必ずテストを実行する
