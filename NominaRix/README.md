# NominaRix

**Procesamiento de nóminas por lotes, con trazabilidad desde el fichero de entrada hasta el resultado de cada ejecución.**

NominaRix recibe ficheros CSV o JSON, valida y calcula cada nómina, guarda los resultados en PostgreSQL y registra las incidencias del lote. La consola web permite generar datos de prueba, lanzar ejecuciones, consultar el historial y descargar informes. El proyecto permite comparar el procesamiento secuencial y paralelo y observar qué ocurre al ejecutar dos veces el mismo lote.

**Stack:** Java 21 · Spring Boot 4.0.10 · Spring Batch 6 · PostgreSQL 16 · Angular 19 · OpenPDF · Docker Compose · Prometheus · Grafana

[Arranque rápido](#arranque-rápido) · [Demo](#demo-de-procesamiento-y-reproceso) · [Arquitectura](#arquitectura) · [Formatos de entrada](#formatos-de-entrada) · [API](#referencia-de-la-api) · [Desarrollo](#desarrollo-local)

> Las reglas de cálculo son las del proyecto. Usa datos sintéticos para explorar la consola y compartir informes. La API y las descargas se ofrecen sin autenticación en este entorno local.

## Arranque rápido

Necesitas Docker con Compose v2 y el motor de contenedores en marcha. Ejecuta los comandos desde la raíz del repositorio. Los ejemplos de terminal usan PowerShell.

```powershell
if (-not (Test-Path .env)) {
    Copy-Item .env.example .env
}
```

Antes de arrancar, configura `POSTGRES_PASSWORD` y `GRAFANA_PASSWORD` en `.env`. Compose lee ese fichero automáticamente.

```powershell
docker compose up -d --build
docker compose ps
Invoke-RestMethod http://127.0.0.1:8080/actuator/health
```

Espera a que el endpoint de salud responda con `UP` y abre la consola. La primera compilación descarga las imágenes y las dependencias de Maven y npm.

| Servicio | Dirección por defecto | Uso |
| --- | --- | --- |
| Consola Angular | http://localhost:4200 | Operar lotes, revisar el historial y consultar nóminas |
| API Spring Boot | http://localhost:8080 | Lanzar trabajos y consultar resultados por HTTP |
| PostgreSQL | `localhost:5432` | Datos de negocio, incidencias y metadatos de Spring Batch |
| Prometheus | http://localhost:9090 | Consultar métricas y estado de los targets |
| Grafana | http://localhost:3000 | Dashboard **Nominarix - Batch Observability** |

Grafana usa `GRAFANA_USER` (por defecto, `admin`) y `GRAFANA_PASSWORD`. Los ficheros de entrada y los PDF quedan en `data/input/` y `data/reports/` del equipo. PostgreSQL, Prometheus y Grafana usan volúmenes de Docker. Puedes detener el entorno con `docker compose down` y conservar esos datos.

## Demo de procesamiento y reproceso

En **Operaciones**, genera un CSV, elige el modo de ejecución y lanza el lote. Al terminar, revisa los contadores de inserciones, duplicados y omisiones. Abre el diagnóstico para ver los errores por código y descargar el CSV o el PDF. **Historial** muestra las ejecuciones anteriores y **Nóminas** permite filtrar los registros persistidos por periodo y empleado.

La misma prueba se puede hacer por API. El ejemplo usa 1.000 filas y un periodo de demostración. Si ese periodo ya tiene datos del generador en tu entorno, elige otro para observar inserciones en la primera ejecución.

```powershell
$api = 'http://127.0.0.1:8080/api/v1'
$period = '2026-12'
$file = "demo-$period.csv"

$generated = Invoke-RestMethod -Method Post -Uri "$api/datasets/generate?format=CSV&count=1000&invalidRate=0.03&period=$period&fileName=$file"

$file = ($generated.filePath -split '[/\\]')[-1]
$body = @{
    inputFile = $file
    inputFormat = 'CSV'
    executionMode = 'SEQUENTIAL'
} | ConvertTo-Json

$first = Invoke-RestMethod -Method Post -Uri "$api/jobs/payroll" -ContentType 'application/json' -Body $body
$firstId = $first.jobExecutionId
Invoke-RestMethod "$api/jobs/$firstId" | ConvertTo-Json -Depth 6
```

`invalidRate=0.03` indica la probabilidad de generar una fila inválida. El número de incidencias puede variar. Consulta el estado y los pasos hasta que termine el procesamiento y, si el lote ha finalizado correctamente, ejecuta de nuevo el mismo fichero.

```powershell
$second = Invoke-RestMethod -Method Post -Uri "$api/jobs/payroll" -ContentType 'application/json' -Body $body
$secondId = $second.jobExecutionId
Invoke-RestMethod "$api/jobs/$secondId" | ConvertTo-Json -Depth 6

Invoke-RestMethod "$api/jobs/$firstId/errors/summary?samples=3" | ConvertTo-Json -Depth 8
Invoke-WebRequest "$api/jobs/$firstId/errors/export-csv" -OutFile errors.csv
Invoke-WebRequest "$api/jobs/$firstId/error-report" -OutFile error-report.pdf
```

En una base de datos sin esas nóminas, la primera ejecución inserta las filas válidas. La segunda tiene otro ID y el mismo contenido: `alreadyProcessed` indica que el fichero ya se lanzó y `previousJobExecutionId` referencia una ejecución anterior. Las filas válidas que ya existen se cuentan como duplicadas. Las inválidas vuelven a quedar registradas en el diagnóstico de esa ejecución.

Para subir un fichero propio, envíalo como multipart y usa el `fileName` que devuelve la API como `inputFile`.

```powershell
curl.exe --fail -F "file=@mis-nominas.csv" "$api/datasets/upload"
```

## Arquitectura

```mermaid
flowchart LR
    UI["Consola Angular"] --> API["API REST"]
    API --> Files["Ficheros CSV / JSON"]
    API --> Job["Spring Batch"]
    Files --> Job
    Job --> Reader["Lectura en streaming"]
    Reader --> Processor["Validación y cálculo"]
    Processor --> Writer["Escritura por chunks"]
    Writer --> DB[("PostgreSQL")]
    Reader -->|Omisiones| Errors["Registro de incidencias"]
    Processor -->|Omisiones| Errors
    Writer -->|Omisiones| Errors
    Errors --> DB
    DB --> Report["Informe PDF con OpenPDF"]
    Report --> API
    DB --> API
    API -->|Métricas Actuator| Prom["Prometheus"]
    Prom --> Grafana["Grafana"]
```

### Del fichero a PostgreSQL

1. **Entrada.** El usuario sube un CSV/JSON o crea uno con el generador. El lanzamiento recibe el nombre del fichero dentro del directorio de entrada y calcula su SHA-256 para consultar si ese contenido ya se usó.
2. **Lectura.** Spring Batch selecciona el lector por formato explícito o por extensión. Ambos lectores trabajan registro a registro. El modo paralelo sincroniza el acceso al lector y distribuye el procesamiento de los chunks entre los hilos del pool.
3. **Validación y cálculo.** El procesador comprueba identidad, periodo, contrato, formato del IBAN e importes. La calculadora obtiene bruto, retenciones, cotizaciones y neto con `BigDecimal` y redondeo monetario `HALF_UP`.
4. **Persistencia.** El writer agrupa los valores del chunk en arrays SQL y ejecuta un `INSERT … SELECT unnest(…) ON CONFLICT DO NOTHING`. PostgreSQL devuelve el número de filas insertadas. La diferencia entre las filas enviadas y las insertadas da el número de duplicados.
5. **Diagnóstico.** El listener registra las filas omitidas junto con la fase de lectura, procesamiento o escritura y su código de error. El paso final genera un PDF. La API permite consultar el resumen y descargar las incidencias en CSV.

### Qué protege la idempotencia

La huella del **fichero** identifica contenido idéntico y sirve para avisar al operador. Cambiar una fila o renombrar el fichero tiene efectos distintos: cambiar el contenido cambia la huella, mientras que renombrarlo conserva la huella.

La clave de **cada nómina** se calcula a partir de `employeeId`, `payrollPeriod` y `taxId` y tiene una restricción única en PostgreSQL. Dos ficheros diferentes pueden contener la misma nómina. Si la clave ya existe, la fila original se conserva. Corregir importes de una nómina ya insertada requiere un flujo de actualización distinto del reproceso de incidencias.

### Omisiones, reintentos y commits

Los errores de parseo y de validación que Spring Batch clasifica como omitibles consumen el presupuesto de `skip-limit`. Los fallos transitorios de PostgreSQL se reintentan con espera exponencial a partir de 500 ms, multiplicador 2 y un tope de 5 s. Al superar los límites, el paso de procesamiento puede quedar en `FAILED`. El flujo intenta generar el informe aunque falle el paso de carga y conserva el estado general `FAILED`. Consulta `steps[].status` para localizar el fallo.

La transacción cubre un chunk. Una ejecución interrumpida puede haber confirmado los chunks anteriores. Para saber cuántas nóminas nuevas quedaron guardadas consulta `metrics.insertedCount`; el `writeCount` técnico de Spring Batch también puede contar filas enviadas al writer que PostgreSQL descartó por duplicadas.

### Datos y trazabilidad

| Tabla | Responsabilidad |
| --- | --- |
| `BATCH_*` | Instancias, ejecuciones, parámetros, contexto y estado de cada paso |
| `payroll_records` | Nóminas calculadas con la clave única de idempotencia |
| `payroll_processing_errors` | Incidencias del lote, consultables por ID de ejecución |
| `payroll_file_audit` | Huella y metadatos del fichero asociado a la ejecución |
| `payroll_job_metrics` | Contadores de inserciones, duplicados y omisiones por ejecución |

Flyway aplica las [migraciones](src/main/resources/db/migration) al arrancar. La migración V3 prepara las tablas de Spring Batch 6 y conserva las ejecuciones y los identificadores al actualizar una base de Spring Batch 5. La vista de nóminas enmascara el identificador fiscal y oculta el IBAN. Los ficheros de entrada, la base de datos y los informes de diagnóstico pueden contener datos personales.

## Formatos de entrada

**CSV.** Primera fila de cabecera, separador coma y punto decimal en los importes. El lector asigna los campos por posición.

```csv
employeeId,taxId,fullName,payrollPeriod,contractType,iban,baseSalary,overtimePay,bonuses,currency
EMP001,10000000A,Persona de Prueba,2026-12,INDEFINIDO,ES9121000418450200051332,2400.00,120.00,75.00,EUR
```

**JSON.** Array de objetos con los mismos campos. Los importes se expresan como números.

```json
[
  {
    "employeeId": "EMP001",
    "taxId": "10000000A",
    "fullName": "Persona de Prueba",
    "payrollPeriod": "2026-12",
    "contractType": "INDEFINIDO",
    "iban": "ES9121000418450200051332",
    "baseSalary": 2400.00,
    "overtimePay": 120.00,
    "bonuses": 75.00,
    "currency": "EUR"
  }
]
```

El periodo usa `YYYY-MM`. Los contratos admitidos son `INDEFINIDO`, `TEMPORAL`, `PRACTICAS` y `AUTONOMO_COLABORADOR`. Los campos `overtimePay` y `bonuses` vacíos se tratan como cero, y la moneda vacía toma el valor `EUR`. Los dos ejemplos representan la misma clave de nómina. La exportación de errores contiene metadatos de diagnóstico y el contenido disponible de la fila. Para reprocesar, reconstruye las filas corregidas con el esquema de entrada.

## Referencia de la API

Todas las rutas de negocio comienzan por `/api/v1`.

| Método | Ruta | Entrada y resultado |
| --- | --- | --- |
| POST | `/datasets/generate` | `format` (CSV o JSON), `count` (1 a 1.000.000), `invalidRate` (0 a 1), `period` y `fileName` opcional. Devuelve ruta y metadatos del fichero generado. |
| POST | `/datasets/upload` | Multipart con campo `file`, extensión `.csv` o `.json` y límite de petición de 100 MB. Devuelve nombre y huella. |
| POST | `/jobs/payroll` | JSON con `inputFile`, `inputFormat` opcional y `executionMode` opcional (por defecto, `SEQUENTIAL`). Responde `202` con `jobExecutionId`. Un ejecutor en segundo plano procesa los lotes de uno en uno. |
| GET | `/jobs/{id}` | Estado, modo, tiempos, métricas y resultado de cada paso. |
| GET | `/jobs` | Historial paginado. `page` empieza en 0, `size` vale 20 por defecto y admite hasta 100. |
| GET | `/jobs/{id}/errors/summary` | Incidencias agrupadas por código, con `samples` de 1 a 20 (por defecto, 3). |
| GET | `/jobs/{id}/errors/export-csv` | Descarga del CSV de diagnóstico. |
| GET | `/jobs/{id}/error-report` | Descarga del PDF. Devuelve `404` si la ejecución o su fichero de informe no están disponibles. |
| GET | `/payrolls` | Nóminas paginadas. Admite filtros opcionales `period`, `employeeId`, `page` y `size`. |

Los errores gestionados por la API se describen con `ProblemDetail`. Para comprobar disponibilidad y métricas se usan `/actuator/health` y `/actuator/prometheus`, fuera del prefijo de la API.

## Configuración y observabilidad

Los puertos publicados por Compose se ajustan mediante `POSTGRES_PORT`, `BACKEND_PORT`, `FRONTEND_PORT`, `PROMETHEUS_PORT` y `GRAFANA_PORT`. Los servicios se comunican con sus puertos internos: Nginx y Prometheus usan `backend:8080`, y el backend accede a `postgres:5432`.

| Ajuste del backend | Valor inicial | Efecto |
| --- | --- | --- |
| `NOMINARIX_INPUT_DIR` | `./data/input` | Directorio de entrada |
| `NOMINARIX_REPORT_DIR` | `./data/reports` | Directorio de PDF |
| `NOMINARIX_CHUNK_SIZE` | `500` | Registros por chunk |
| `NOMINARIX_SKIP_LIMIT` | `5000` | Límite de errores omitibles |
| `NOMINARIX_CONCURRENCY` | `4` | Hilos del pool en modo paralelo. El ejecutor de chunks de Spring Batch 6 admite hasta cuatro chunks en vuelo en esta configuración. |
| `nominarix.batch.retry-limit` | `3` | Límite de reintentos de Spring Batch |
| `nominarix.batch.max-errors-in-pdf` | `2000` | Límite de incidencias detalladas en el PDF |

Al ejecutar Java en local, las variables se establecen en el entorno del proceso. Para cambiar los ajustes del batch en Docker, pásalos al servicio `backend` mediante su bloque `environment` o un fichero Compose de override. Los valores de `.env` por sí solos sirven para interpolar las variables referenciadas por Compose.

Prometheus recoge métricas cada cinco segundos y Grafana tiene preconfigurados el origen de datos y el dashboard. Puedes observar la duración de los lotes, el rendimiento de los chunks, la memoria JVM, el uso de conexiones de HikariCP y los contadores de inserciones, duplicados y omisiones. Usa el filtro por modo para explorar secuencial y paralelo. Para comparar tiempos de inserción, ejecuta ambos modos sobre conjuntos equivalentes que partan sin esas claves en la base de datos. Repetir el mismo fichero sobre la misma base mide principalmente el tratamiento de duplicados.

## Desarrollo local

Para trabajar fuera de los contenedores de aplicación necesitas **JDK 21**, **Maven 3.9**, **Node.js 22** con npm y Docker para PostgreSQL y las pruebas de integración.

```powershell
docker compose up -d postgres
$env:POSTGRES_PASSWORD = Read-Host 'Introduce el POSTGRES_PASSWORD de .env'
mvn spring-boot:run
```

Si usas valores de PostgreSQL distintos de los predeterminados, exporta también `POSTGRES_DB`, `POSTGRES_USER` y `POSTGRES_PORT` antes de iniciar Maven. El backend local escucha en el puerto `8080` por defecto. En otra terminal, inicia Angular con su proxy de desarrollo hacia esa API.

```powershell
Set-Location frontend
npm ci
npm start
```

Abre http://localhost:4200. Si ya hay un backend o frontend de Compose usando esos puertos, para esos dos servicios antes de iniciar los procesos locales.

### Pruebas y análisis de calidad

```powershell
# Desde la raíz
mvn verify

# Desde frontend/
npm ci
npm run test:coverage
npm run build
```

- **Backend.** JUnit y MockMvc cubren dominio y API. Testcontainers ejecuta las pruebas de integración de Spring Batch y SQL sobre PostgreSQL, con Docker disponible para Maven. JaCoCo comprueba los umbrales configurados de líneas y ramas en `verify` (100 % en ambos casos). El informe queda en `target/site/jacoco/index.html`.
- **Frontend.** Jasmine y Karma ejecutan las pruebas con ChromeHeadless. Si Chrome está en una ruta no estándar, configura `CHROME_BIN`. El comando con cobertura aplica los umbrales de `frontend/karma.conf.js` y genera el HTML en `frontend/coverage/nominarix-frontend/index.html` y LCOV en `frontend/coverage/lcov.info`.
- **SonarQube.** Requiere una instancia aparte. [sonar-project.properties](sonar-project.properties) referencia JaCoCo y LCOV. Genera ambos informes antes del análisis y configura `SONAR_HOST_URL` y `SONAR_TOKEN` en el entorno antes de ejecutar `sonar-scanner` desde la raíz.

### Dónde tocar el código

| Cambio | Directorio o fichero |
| --- | --- |
| Endpoints y respuestas de error | [api/](src/main/java/com/nominarix/api) |
| Modos, chunks, skips y retries | [BatchConfig.java](src/main/java/com/nominarix/batch/config/BatchConfig.java) |
| Reglas de negocio, importes y clave de nómina | [domain/service/](src/main/java/com/nominarix/domain/service) |
| Escritura y contadores de inserción | [IdempotentPayrollWriter.java](src/main/java/com/nominarix/batch/writer/IdempotentPayrollWriter.java) |
| Consultas y auditoría | [PayrollQueryService.java](src/main/java/com/nominarix/query/PayrollQueryService.java) |
| Esquema de base de datos | [db/migration/](src/main/resources/db/migration). Añade una nueva migración versionada para los cambios de esquema. |
| Consola y acceso a la API desde Angular | [frontend/src/app/](frontend/src/app) |
| Dashboard, datasource y scraping | [docker/](docker) |

## Solución de problemas

| Síntoma | Qué comprobar |
| --- | --- |
| Compose pide `POSTGRES_PASSWORD` o `GRAFANA_PASSWORD` | Confirma que `.env` está junto a `docker-compose.yml` y que ambas variables tienen valor. Ejecuta `docker compose config --quiet` para validar sin imprimir la configuración interpolada. |
| La API tarda en arrancar o devuelve 502 al abrir la consola | Revisa `docker compose ps`, `docker compose logs backend postgres` y `/actuator/health`. |
| `localhost` agota el tiempo de espera en Windows | Prueba el mismo puerto con `127.0.0.1` para comprobar el acceso por IPv4. |
| El backend local rechaza la conexión a PostgreSQL | Comprueba que `postgres` está saludable, el puerto local coincide con el publicado y Java recibe la contraseña en su entorno. |
| La subida devuelve 413 | Revisa el tamaño total de la petición multipart. Nginx y Spring limitan la petición a 100 MB. |
| El PDF devuelve 404 | Comprueba el estado de `generateErrorReportStep` y que el fichero siga presente en `data/reports/`. |
| Un lote grande supera el presupuesto de omisiones | Consulta el estado del paso y el resumen de errores, y ajusta la tasa de filas inválidas del generador o corrige el fichero. |
| Testcontainers no encuentra Docker | Comprueba `docker info` desde la terminal en la que ejecutas Maven. El proyecto usa la versión de Testcontainers gestionada por Spring Boot. |
