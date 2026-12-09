# Nominarix

Procesador masivo de nóminas y recibos de nivel *enterprise* construido con **Java 21**, **Spring Boot 3.4**, **Spring Batch**, **PostgreSQL**, **OpenPDF**, un frontend **Angular 19** (standalone, signals) y observabilidad con **Prometheus + Grafana**.

Ingiere ficheros grandes (+100.000 registros CSV o JSON) en *streaming*, aplica validaciones de negocio y cálculos financieros deterministas con `BigDecimal`, tolera fallos sin abortar el lote, garantiza idempotencia en reejecuciones, reintenta errores transitorios de base de datos y genera un informe PDF con los errores encontrados.

---

## Arquitectura y Flujo del Pipeline

```text
  CSV / JSON (+100k)
         │  (Streaming: FlatFileItemReader / JsonItemReader envuelto en SynchronizedItemStreamReader)
         ▼
  executionModeDecider  ── executionMode = SEQUENTIAL | PARALLEL
         │
         ├── processPayrollStepSequential  (SyncTaskExecutor, 1 hilo)
         └── processPayrollStepParallel    (ThreadPoolTaskExecutor, nominarix.batch.concurrency hilos)
               ├── PayrollItemProcessor ──▶ PayrollValidator + PayrollCalculator (BigDecimal HALF_UP, SHA-256)
               ├── PayrollSkipListener  ──▶ Persiste errores READ / PROCESS / WRITE en payroll_processing_errors
               └── IdempotentPayrollWriter ──▶ INSERT ... SELECT unnest(...) ON CONFLICT DO NOTHING
                       │   (conteo exacto: insertados = filas afectadas; duplicados = chunk − insertados)
                       └──▶ payroll_job_metrics (inserted_count, duplicate_count, skipped_count)
         │
         ▼
  generateErrorReportStep
    └── PayrollErrorReportService (OpenPDF) ──▶ error-report-job-<id>.pdf
```

### Decisiones Técnicas Clave
- **Cálculo financiero exacto:** `PayrollCalculator` opera exclusivamente con `BigDecimal` y `RoundingMode.HALF_UP` (escala 2), con tramos de IRPF en `IRPF_BRACKETS` y tasas de Seguridad Social por `ContractType`.
- **Idempotencia con conteo exacto:** cada nómina tiene una clave SHA-256 determinista (`employeeId | payrollPeriod | taxId`) con `UNIQUE(idempotency_key)`. El writer envía el chunk como arrays SQL en un único `INSERT ... SELECT unnest(...) ON CONFLICT DO NOTHING`, cuyo número de filas afectadas es exactamente lo insertado. No se usa `batchUpdate` porque con `reWriteBatchedInserts=true` el driver devuelve `SUCCESS_NO_INFO` y no permite distinguir insertados de duplicados.
- **Tolerancia a fallos:** los errores de parseo y de validación se omiten (`skip`) hasta `skip-limit` y se persisten en `payroll_processing_errors`. Los errores transitorios de BD (`TransientDataAccessException`, `CannotAcquireLockException`) se **reintentan** con backoff exponencial (500 ms → ×2 → máx. 5 s) hasta `retry-limit`.
- **Paralelismo acotado:** el modo `PARALLEL` reparte chunks entre `concurrency` hilos (por defecto 4). El reader está sincronizado y el pool de HikariCP (máx. 20) tiene margen para ese número de hilos.
- **Seguridad en la API:** validación de entrada (`@Valid`, `@Validated`), prevención de *path traversal* en ficheros de entrada y en subidas (nombre saneado, solo `.csv`/`.json`, máx. 100 MB), SHA-256 de cada fichero para avisar de reprocesos, respuestas RFC 7807 (`ProblemDetail`) y datos sensibles de nóminas protegidos (IBAN no expuesto, NIF enmascarado).

---

## Requisitos Previos

- **JDK 21+** (ej. `C:\Program Files\Java\jdk-21.0.12`)
- **Docker** y **Docker Compose**
- **Maven 3.9+**

---

## Puesta en Marcha y Comandos

### 1. Levantar PostgreSQL, Prometheus y Grafana
```powershell
docker compose up -d
docker compose ps
```
- **PostgreSQL:** `localhost:5432` (usuario `nominarix`, contraseña en `POSTGRES_PASSWORD` del `.env`)
- **Prometheus:** `http://localhost:9090` (scrapea `host.docker.internal:8080/actuator/prometheus` cada 5 s)
- **Grafana:** `http://localhost:3000` (usuario `admin`, contraseña en `GRAFANA_PASSWORD` del `.env`), dashboard **Nominarix - Batch Observability** pre-provisionado.

### 2. Compilar y ejecutar tests (JDK 21)
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

mvn test
```
El test de integración (`PayrollJobIntegrationTest`) usa **Testcontainers** y necesita Docker accesible desde Maven. Ver [Solución de problemas](#solución-de-problemas).

#### Cobertura de código
```powershell
# Backend: tests + informe JaCoCo (target/site/jacoco/index.html) + puerta de calidad
mvn verify
# La puerta falla el build si la cobertura de LÍNEAS baja del 75 %.

# Frontend: tests + cobertura (frontend/coverage/nominarix-frontend/index.html y lcov.info)
cd frontend
npm run test:coverage
```

| Capa | Herramienta | Umbral (build falla si baja) |
| :--- | :--- | :--- |
| Backend (Java) | JaCoCo (`check` en `verify`) | Líneas ≥ 100 %, ramas ≥ 100 % |
| Frontend (TypeScript) | Karma + Istanbul (`karma.conf.js`) | Sentencias, líneas, funciones y ramas ≥ 100 % |

**Estado actual:** 100 % de líneas, instrucciones y ramas en backend y frontend; SonarQube muestra 100 % de cobertura.

**Qué se excluye, y por qué:** solo los puntos de entrada que arrancan la aplicación, porque no son unit-testables sin levantar el contenedor completo:
- `NominarixApplication.main` (excluido en JaCoCo y en `sonar.coverage.exclusions`).
- `frontend/src/main.ts` (excluido en `sonar.coverage.exclusions`).

No se excluye ninguna clase de lógica de negocio.

**Tipos de test:**
- `PayrollQueryIntegrationTest`, `PayrollJobIntegrationTest`: SQL y job real sobre PostgreSQL con Testcontainers.
- Controladores: MockMvc en modo standalone con el servicio simulado.
- Dominio (validador, calculadora, claves de idempotencia), lectores y listeners: tests unitarios con ficheros temporales cuando hace falta.
- Frontend: servicio con `HttpTestingController` y componente con sus manejadores.

Si una rama nueva no se cubre, el build falla: es intencionado, para que la cobertura no baje sin que nadie lo note.

### 3. Empaquetar y arrancar la aplicación
```powershell
mvn clean package -DskipTests
java -jar target/nominarix-batch-1.0.0-SNAPSHOT.jar
```
Flyway aplica automáticamente las migraciones `V1` (esquema base) y `V2` (auditoría de ficheros y métricas de idempotencia).

### 4. Flujo de prueba: generar, lanzar en paralelo y diagnosticar
```powershell
# 1. Generar dataset CSV de 100.000 registros (3 % inválidos)
curl -X POST "http://localhost:8080/api/v1/datasets/generate?format=CSV&count=100000&invalidRate=0.03&period=2026-12"

# 2. Lanzar el job en modo PARALLEL (o "SEQUENTIAL", valor por defecto)
curl -X POST "http://localhost:8080/api/v1/jobs/payroll" `
  -H "Content-Type: application/json" `
  -d '{"inputFile":"payroll-100000.csv","inputFormat":"CSV","executionMode":"PARALLEL"}'

# 3. Estado, métricas exactas (insertados / duplicados / omitidos) y steps (sustituir {id})
curl "http://localhost:8080/api/v1/jobs/{id}"

# 4. Diagnóstico de errores agrupados por motivo
curl "http://localhost:8080/api/v1/jobs/{id}/errors/summary?samples=3"

# 5. CSV de errores listo para corregir y reprocesar
curl -o errors.csv "http://localhost:8080/api/v1/jobs/{id}/errors/export-csv"

# 6. Informe PDF de errores
curl -o error-report.pdf "http://localhost:8080/api/v1/jobs/{id}/error-report"
```

Para subir un fichero propio en lugar de generarlo:
```powershell
curl -F "file=@mis-nominas.csv" http://localhost:8080/api/v1/datasets/upload
```
La respuesta incluye `fileName` (para lanzar el job) y `alreadyProcessed` con `previousJobExecutionId` si ese contenido ya se procesó.

### 5. Frontend Angular (Consola de Operaciones)
```powershell
# En desarrollo local (proxy /api -> http://localhost:8080)
cd frontend
npm install
npm start
# Abrir http://localhost:4200

# Tests unitarios (Karma + ChromeHeadless)
npm test

# O todo en contenedor (Nginx en http://localhost:4200)
docker compose up -d --build frontend
```

La consola tiene tres pestañas:
- **Operaciones:** subida con arrastrar y soltar (con aviso de contenido ya procesado), generador de datasets, selector de modo `SEQUENTIAL` / `PARALLEL`, monitor con KPIs de leídos, insertados, duplicados y omitidos, y modal de diagnóstico con descarga de CSV de reproceso y PDF.
- **Historial:** ejecuciones paginadas desde PostgreSQL.
- **Nóminas:** auditoría de `payroll_records` con filtros por periodo y empleado.

### 6. Análisis de calidad con SonarQube
SonarQube corre en Docker (`http://localhost:9000`). La configuración del proyecto está en `sonar-project.properties`, y el token se lee de la variable `SONAR_TOKEN`, nunca del fichero versionado.

1. En SonarQube: **My Account → Security → Generate Tokens**. Copia el token.
2. Pégalo en `.env` (fichero ignorado por git):
   ```
   SONAR_TOKEN=squ_xxxxxxxxxxxxxxxx
   SONAR_HOST_URL=http://localhost:9000
   ```
3. Genera el análisis de cobertura de Java (opcional, para que Sonar muestre cobertura):
   ```powershell
   mvn verify
   ```
4. Ejecuta el escáner con Docker, desde la raíz del proyecto:
   ```powershell
   docker run --rm --env-file .env -e SONAR_HOST_URL=http://host.docker.internal:9000 -v "${PWD}:/usr/src" sonarsource/sonar-scanner-cli
   ```
   `-e SONAR_HOST_URL` sobrescribe la URL de `.env` porque dentro del contenedor `localhost` no apunta al host. El escáner toma `SONAR_TOKEN` del mismo `.env`.

El análisis cubre `src/main/java`, `frontend/src` y los tests de ambos lados. Excluye `target/`, `node_modules/`, `frontend/dist/` y `data/`.

---

## Endpoints

### Operaciones de batch
| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `POST` | `/api/v1/datasets/generate` | Genera un CSV o JSON sintético en `input-dir` |
| `POST` | `/api/v1/datasets/upload` | Sube `.csv`/`.json` (multipart, máx. 100 MB); devuelve SHA-256 y aviso de reproceso |
| `POST` | `/api/v1/jobs/payroll` | Lanza el job sobre un fichero de `input-dir`; acepta `executionMode` `SEQUENTIAL` o `PARALLEL` |
| `GET` | `/api/v1/jobs/{id}` | Estado, `executionMode`, métricas (`insertedCount`, `duplicateCount`, `skippedCount`) y steps |
| `GET` | `/api/v1/jobs/{id}/error-report` | Informe PDF de errores (`application/pdf`) |

### Historial, errores y auditoría
| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/api/v1/jobs?page=0&size=20` | Historial paginado desde `BATCH_JOB_EXECUTION` con métricas de negocio |
| `GET` | `/api/v1/jobs/{id}/errors/summary?samples=3` | Errores agrupados por código (`PARSE_ERROR`, `INVALID_IBAN`, `NEGATIVE_AMOUNT`…) con conteo y muestras |
| `GET` | `/api/v1/jobs/{id}/errors/export-csv` | CSV de errores (`line_number,phase,error_code,employee_id,error_message,raw_payload`) para reproceso |
| `GET` | `/api/v1/payrolls?period=YYYY-MM&employeeId=…&page=0&size=20` | Nóminas persistidas; IBAN oculto, NIF enmascarado |

### Observabilidad
| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/actuator/prometheus` | Métricas Micrometer: `nominarix_records_inserted_total`, `nominarix_records_duplicates_total` (etiqueta `mode`), `nominarix_records_skipped_total` (etiqueta `phase`), `spring_batch_*`, `hikaricp_*` |
| `GET` | `/actuator/health` | Estado de la aplicación |

### Errores
Los errores de validación y de negocio se devuelven como RFC 7807 (`application/problem+json`).

---

## Observabilidad en Grafana

El dashboard **Nominarix - Batch Observability** (v2) incluye:
- **Registros procesados, omitidos, duración media, jobs activos** (fila superior).
- **Throughput y latencia de chunks**, memoria heap y pool HikariCP.
- **Insertados y duplicados (idempotencia):** totales, ratio de duplicados global, omitidos por fase.
- **Modo de ejecución:** insertados vs duplicados por `mode` (`SEQUENTIAL` / `PARALLEL`), throughput por modo, ratio de duplicados por modo y omitidos por fase.

---

## Solución de problemas

### Testcontainers no conecta con Docker (`Could not find a valid Docker environment`, HTTP 400)
**Diagnóstico:** Docker Desktop responde a la CLI, pero la librería cliente de Testcontainers 1.20.x negocia la versión de API 1.32 y el daemon actual (Docker 29) exige un mínimo de 1.44. Por eso el ping devuelve `400 Bad Request` en ambos pipes (`npipe` y `EnvironmentAndSystemPropertyClientProviderStrategy`).

**Solución aplicada:** subir `testcontainers.version` a **1.21.4** en `pom.xml`. La variable `DOCKER_API_VERSION` no sirve con la versión anterior de docker-java.

### La aplicación no arranca: `Connection to localhost:5432 refused`
PostgreSQL no está levantado. Arráncalo con `docker compose up -d postgres` y espera a que esté `healthy`.

---

## Guía Rápida de Mantenimiento
- **Cambiar tramos de IRPF o tasas SS:** editar `IRPF_BRACKETS` o las constantes `SS_*` en `PayrollCalculator.java`.
- **Cambiar topes salariales o formatos:** editar las constantes en `PayrollValidator.java`.
- **Ajustar chunk, skips, reintentos y paralelismo:** `NOMINARIX_CHUNK_SIZE`, `NOMINARIX_SKIP_LIMIT`, `nominarix.batch.retry-limit` y `NOMINARIX_CONCURRENCY` en `.env` o `application.yml`.
- **Añadir una migración:** nuevo fichero `V<n>__descripcion.sql` en `src/main/resources/db/migration`. No modificar migraciones ya aplicadas.
