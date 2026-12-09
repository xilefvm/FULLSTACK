<div align="center">

# 💶 Nominarix

### Procesador masivo de nóminas y recibos, con diagnóstico, reproceso y observabilidad

![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.4-6DB33F?logo=springboot&logoColor=white)
![Spring Batch](https://img.shields.io/badge/Spring%20Batch-5-6DB33F)
![Angular](https://img.shields.io/badge/Angular-19-DD0031?logo=angular&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql&logoColor=white)
![Coverage](https://img.shields.io/badge/cobertura-100%25-brightgreen)
![License](https://img.shields.io/badge/licencia-MIT-blue)

Ingiere ficheros de **más de 100.000 registros** (CSV o JSON) en *streaming*, valida cada nómina, calcula importes con `BigDecimal` y garantiza que **reejecutar el mismo fichero nunca duplica datos**. Lo que falla no para el lote: queda registrado, agrupado y listo para corregir y reprocesar.

[Características](#-características) · [Arquitectura](#-arquitectura) · [Puesta en marcha](#-puesta-en-marcha) · [API](#-api) · [Calidad](#-tests-y-calidad) · [Problemas](#-solución-de-problemas)

</div>

---

## ✨ Características

| | Qué te da |
|---|---|
| 📥 **Ingesta en streaming** | CSV y JSON sin cargar el fichero en memoria. Subida con arrastrar y soltar, de hasta 100 MB. |
| 🧮 **Cálculo exacto** | IRPF por tramos y cotizaciones de Seguridad Social por tipo de contrato, todo con `BigDecimal` y redondeo `HALF_UP`. |
| 🔁 **Idempotencia real** | Cada nómina tiene una clave SHA-256 única. Reejecutar un fichero cuenta los duplicados en vez de insertarlos otra vez. |
| 🛟 **Tolerancia a fallos** | Los registros erróneos se omiten (hasta un límite) y se guardan. Los errores transitorios de base de datos se reintentan con backoff exponencial. |
| ⚡ **Modo paralelo** | `SEQUENTIAL` o `PARALLEL` con un número de hilos configurable. El pool de HikariCP está dimensionado para ello. |
| 🩺 **Diagnóstico** | Resumen de errores agrupado por código, CSV listo para reproceso e informe PDF generado con OpenPDF. |
| 🖥️ **Consola Angular** | Operaciones, historial paginado y auditoría de nóminas con filtros por periodo y empleado. |
| 📊 **Observabilidad** | Métricas Micrometer en Prometheus y un dashboard de Grafana pre-provisionado. |
| 🔐 **Datos protegidos** | El IBAN no se expone en la API y el NIF aparece enmascarado. Los ficheros se sanean contra *path traversal*. |

---

## 🏗️ Arquitectura

```mermaid
flowchart LR
    A[📄 CSV / JSON<br/>+100.000 registros] --> B[Reader en streaming]
    B --> C{executionMode}
    C -->|SEQUENTIAL| D[1 hilo]
    C -->|PARALLEL| E[N hilos<br/>nominarix.batch.concurrency]
    D --> F[Processor<br/>validación + cálculo]
    E --> F
    F -->|válido| G[Writer idempotente<br/>INSERT … ON CONFLICT DO NOTHING]
    F -->|error| H[(payroll_processing_errors)]
    G --> I[(payroll_records)]
    G --> J[(payroll_job_metrics)]
    H --> K[📑 Resumen · CSV de reproceso · PDF]
```

### Decisiones técnicas

- **Dinero sin sorpresas.** `PayrollCalculator` trabaja solo con `BigDecimal` y `RoundingMode.HALF_UP` a escala 2. Los tramos de IRPF están en una tabla ordenada (`IRPF_BRACKETS`) y las tasas de Seguridad Social dependen de `ContractType`.
- **Conteo exacto en la idempotencia.** El writer envía cada chunk como arrays SQL en un único `INSERT … SELECT unnest(...) ON CONFLICT DO NOTHING`. Las filas afectadas son exactamente los insertados, y los duplicados son el resto del chunk. No se usa `batchUpdate` porque con `reWriteBatchedInserts=true` el driver no permite distinguir insertados de duplicados.
- **Skip y retry por tipo de error.** Los errores de lectura, validación o escritura se omiten hasta `skip-limit` y quedan en `payroll_processing_errors`. Los errores transitorios (`TransientDataAccessException`, `CannotAcquireLockException`) se reintentan hasta `retry-limit` con backoff exponencial.
- **Paralelismo acotado.** El reader está sincronizado y el pool de HikariCP (máx. 20 conexiones) tiene margen para los hilos configurados.
- **API endurecida.** Validación con `@Valid`, errores RFC 7807 (`ProblemDetail`), nombres de fichero saneados y solo `.csv` / `.json`. Cada fichero lleva su SHA-256 para avisar de reprocesos.
- **Esquema versionado.** Flyway gestiona el esquema. Las migraciones ya aplicadas no se modifican nunca.

---

## 🧰 Stack

| Capa | Tecnología |
|---|---|
| Backend | Java 21 · Spring Boot 3.4 · Spring Batch · Spring Retry · Micrometer |
| Datos | PostgreSQL 16 · Flyway · HikariCP |
| Documentos | OpenPDF (informes de errores) |
| Frontend | Angular 19 (standalone components, signals) · Karma + Istanbul |
| Infraestructura | Docker Compose · Nginx · Prometheus · Grafana |
| Calidad | JUnit 5 · Testcontainers 1.21 · JaCoCo · SonarQube |

---

## 📁 Estructura

```text
NominaRix/
├── src/main/java/com/nominarix/
│   ├── api/            # Controladores REST (jobs, datasets, nóminas)
│   ├── batch/          # Configuración del job, reader, processor, writer y listeners
│   ├── domain/         # Modelos, validador y calculadora (sin dependencias de Spring)
│   ├── files/          # Almacenamiento de ficheros de entrada y saneado de rutas
│   ├── query/          # Consultas de historial y auditoría
│   └── report/         # Informe PDF de errores
├── src/main/resources/
│   ├── application.yml
│   └── db/migration/   # V1 (esquema base) · V2 (auditoría y métricas)
├── frontend/           # Consola Angular 19
├── docker/             # Prometheus y Grafana (datasources y dashboards)
├── docker-compose.yml
└── sonar-project.properties
```

---

## 🚀 Puesta en marcha

### Requisitos

- **JDK 21**
- **Maven 3.9+**
- **Docker** y **Docker Compose**
- **Node.js 20+** (solo para la consola Angular)

### 1. Configurar las credenciales

Las contraseñas **no tienen valor por defecto**. Crea tu `.env` a partir de la plantilla:

```powershell
Copy-Item .env.example .env
```

Edita `.env` y define como mínimo:

```ini
POSTGRES_PASSWORD=una-contrasena-larga
GRAFANA_PASSWORD=otra-contrasena-larga
```

> El `.env` está en `.gitignore`: nunca se sube al repositorio.

### 2. Levantar PostgreSQL, Prometheus y Grafana

```powershell
docker compose up -d
docker compose ps        # espera a que postgres esté "healthy"
```

| Servicio | URL | Acceso |
|---|---|---|
| PostgreSQL | `localhost:5432` | usuario `nominarix`, contraseña `POSTGRES_PASSWORD` |
| Prometheus | http://localhost:9090 | scrapea `host.docker.internal:8080/actuator/prometheus` cada 5 s |
| Grafana | http://localhost:3000 | usuario `admin`, contraseña `GRAFANA_PASSWORD` |

### 3. Arrancar la aplicación

Spring Boot **no lee el `.env`**, así que hay que definir la contraseña en el entorno antes de arrancar:

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12"
$env:POSTGRES_PASSWORD = "una-contrasena-larga"   # la misma que en .env

mvn clean package -DskipTests
java -jar target/nominarix-batch-1.0.0-SNAPSHOT.jar
```

Flyway aplica automáticamente las migraciones `V1` y `V2` al arrancar.

### 4. Consola Angular

```powershell
cd frontend
npm install
npm start                         # http://localhost:4200 (proxy /api → localhost:8080)
```

Para ejecutarla en contenedor, con Nginx en el puerto 4200:

```powershell
docker compose up -d --build frontend
```

---

## 🔌 API

Base: `http://localhost:8080/api/v1`. Los errores se devuelven como `application/problem+json` (RFC 7807).

### Ingesta y ejecución

| Método | Ruta | Descripción |
|---|---|---|
| `POST` | `/datasets/generate?format=CSV&count=100000&invalidRate=0.03&period=2026-12` | Genera un dataset sintético en `input-dir` |
| `POST` | `/datasets/upload` | Sube un `.csv` o `.json` (multipart, máx. 100 MB). Devuelve SHA-256 y aviso de reproceso |
| `POST` | `/jobs/payroll` | Lanza el job sobre un fichero de `input-dir`. `executionMode`: `SEQUENTIAL` (por defecto) o `PARALLEL` |

### Estado y diagnóstico

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/jobs?page=0&size=20` | Historial paginado con métricas de negocio |
| `GET` | `/jobs/{id}` | Estado, modo, métricas (`insertedCount`, `duplicateCount`, `skippedCount`) y steps |
| `GET` | `/jobs/{id}/errors/summary?samples=3` | Errores agrupados por código, con conteo y muestras |
| `GET` | `/jobs/{id}/errors/export-csv` | CSV de errores para corregir y reprocesar |
| `GET` | `/jobs/{id}/error-report` | Informe PDF de errores |

### Auditoría

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/payrolls?period=YYYY-MM&employeeId=…&page=0&size=20` | Nóminas persistidas (IBAN oculto, NIF enmascarado) |

### Ejemplo de flujo completo

```powershell
# 1. Generar 100.000 registros con un 3 % de errores
curl -X POST "http://localhost:8080/api/v1/datasets/generate?format=CSV&count=100000&invalidRate=0.03&period=2026-12"

# 2. Lanzar el job en paralelo
curl -X POST "http://localhost:8080/api/v1/jobs/payroll" `
  -H "Content-Type: application/json" `
  -d '{"inputFile":"payroll-100000.csv","inputFormat":"CSV","executionMode":"PARALLEL"}'

# 3. Ver métricas exactas (sustituye {id} por el id devuelto)
curl "http://localhost:8080/api/v1/jobs/{id}"

# 4. Diagnosticar los errores
curl "http://localhost:8080/api/v1/jobs/{id}/errors/summary?samples=3"
```

Para subir un fichero propio, en vez de generarlo:

```powershell
curl -F "file=@mis-nominas.csv" http://localhost:8080/api/v1/datasets/upload
```

La respuesta incluye `fileName` para lanzar el job y `alreadyProcessed` con `previousJobExecutionId` si ese contenido ya se procesó.

### Códigos de error habituales

| Código | Significado |
|---|---|
| `READ_PARSE_ERROR` | La línea o el objeto no se puede leer |
| `INVALID_IBAN` | IBAN con formato no válido |
| `INVALID_TAX_ID` | NIF no válido |
| `INVALID_BASE_SALARY` | Salario base fuera de los topes |
| `INVALID_CONTRACT_TYPE` | Tipo de contrato desconocido |
| `WRITE_ERROR` | El registro no se pudo persistir |

---

## 📊 Observabilidad

**Métricas Micrometer** en `/actuator/prometheus`:

- `nominarix_records_processed_total`
- `nominarix_records_inserted_total`
- `nominarix_records_duplicates_total` (etiqueta `mode`)
- `nominarix_records_skipped_total` (etiqueta `phase`)
- `spring_batch_*` y `hikaricp_*`

**Dashboard «Nominarix - Batch Observability»** (ya provisionado en Grafana):

- KPIs de registros procesados, omitidos, duración media y jobs activos.
- Throughput y latencia por chunk, memoria heap y pool HikariCP.
- Insertados frente a duplicados (ratio de idempotencia) y omitidos por fase.
- Comparativa `SEQUENTIAL` frente a `PARALLEL`.

---

## 🧪 Tests y calidad

```powershell
mvn verify                                  # tests + JaCoCo + puerta de calidad
cd frontend; npm run test:coverage          # tests Angular + cobertura
```

| Capa | Herramienta | Umbral (el build falla si baja) |
|---|---|---|
| Backend (Java) | JaCoCo (`check` en `verify`) | Líneas 100 % · ramas 100 % |
| Frontend (TypeScript) | Karma + Istanbul | Sentencias, líneas, funciones y ramas 100 % |

**Estado actual:** 100 % de cobertura en backend y frontend, y SonarQube lo confirma.

**Lo único excluido** son los puntos de entrada que arrancan la aplicación, porque no son testables sin levantar el contenedor completo: `NominarixApplication.main` y `frontend/src/main.ts`. No se excluye ninguna clase de lógica de negocio.

**Tipos de test:**

- **Integración real:** `PayrollJobIntegrationTest` y `PayrollQueryIntegrationTest` ejecutan SQL y el job completo sobre PostgreSQL con Testcontainers.
- **Controladores:** MockMvc en modo standalone.
- **Dominio:** validador, calculadora y claves de idempotencia, con tests unitarios.
- **Lectores y listeners:** con ficheros temporales cuando hace falta.
- **Frontend:** servicios con `HttpTestingController` y componentes con sus manejadores.

Si una rama nueva no tiene cobertura, el build falla. Es intencionado: la cobertura no puede bajar sin que nadie lo note.

### SonarQube

SonarQube corre en Docker en `http://localhost:9000`. La configuración está en `sonar-project.properties` y el token **nunca** se versiona: se lee de `.env`.

1. En SonarQube: **My Account → Security → Generate Tokens**.
2. Añade a `.env`:
   ```ini
   SONAR_TOKEN=squ_xxxxxxxxxxxxxxxx
   SONAR_HOST_URL=http://localhost:9000
   ```
3. Genera la cobertura de Java y ejecuta el escáner desde la raíz:
   ```powershell
   mvn verify
   docker run --rm --env-file .env -e SONAR_HOST_URL=http://host.docker.internal:9000 -v "${PWD}:/usr/src" sonarsource/sonar-scanner-cli
   ```

`-e SONAR_HOST_URL` sobrescribe la URL de `.env` porque dentro del contenedor `localhost` no apunta al host.

---

## 🩹 Solución de problemas

**Testcontainers no conecta con Docker** (`Could not find a valid Docker environment`, HTTP 400)
Docker Desktop responde a la CLI, pero Testcontainers 1.20.x negocia una versión de API antigua y el daemon actual (Docker 29) exige al menos la 1.44. Solución aplicada: `testcontainers.version` a **1.21.4** en `pom.xml`. `DOCKER_API_VERSION` no sirve con la versión anterior.

**La aplicación no arranca: `Connection to localhost:5432 refused`**
PostgreSQL no está levantado. Ejecuta `docker compose up -d postgres` y espera a que esté `healthy`.

**La aplicación no conecta con PostgreSQL (error de autenticación o de placeholder sin resolver)**
Falta `POSTGRES_PASSWORD` en el entorno del proceso Java. Spring no lee el `.env`: defínela con `$env:POSTGRES_PASSWORD` antes de `java -jar`.

**`docker compose` se queja de `POSTGRES_PASSWORD` o `GRAFANA_PASSWORD`**
Son obligatorias. Defínelas en `.env` (ver [Configurar las credenciales](#1-configurar-las-credenciales)).

**`mvn test` falla con `Java 25 (69) is not supported by the current version of Byte Buddy`**
Mockito no soporta todavía Java 25. Apunta `JAVA_HOME` a un JDK 21 (el que usa el proyecto) antes de ejecutar Maven.

---

## 🛠️ Guía de mantenimiento

| Quiero… | Dónde |
|---|---|
| Cambiar tramos de IRPF o tasas de Seguridad Social | `IRPF_BRACKETS` y las constantes `SS_*` en `PayrollCalculator.java` |
| Cambiar topes salariales o formatos | Constantes en `PayrollValidator.java` |
| Ajustar chunk, skips, reintentos o paralelismo | `NOMINARIX_CHUNK_SIZE`, `NOMINARIX_SKIP_LIMIT`, `nominarix.batch.retry-limit` y `NOMINARIX_CONCURRENCY` en `.env` o `application.yml` |
| Añadir un cambio de esquema | Nuevo fichero `V<n>__descripcion.sql` en `src/main/resources/db/migration`. Nunca modifiques una migración ya aplicada |

---

<div align="center">

Distribuido bajo la **Licencia MIT** · Parte del portfolio [FULLSTACK](https://github.com/xilefvm/FULLSTACK)

<sub>Mantenido por **Fèlix**.</sub>

</div>
