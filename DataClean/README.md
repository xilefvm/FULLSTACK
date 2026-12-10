<div align="center">

# 🧹 DataClean

### Valida ficheros por lotes contra esquemas versionados, sin bloquear la API.

Sube un archivo, recibe un identificador de ejecución y, en segundos, sabes cuántas filas son válidas, cuántas no y **por qué**.
Después descargas el informe de incidencias o corriges las filas rechazadas y revalidas.

![Java 27](https://img.shields.io/badge/Java-27-orange?logo=openjdk&logoColor=white)
![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F?logo=springboot&logoColor=white)
![Spring Batch 6.1](https://img.shields.io/badge/Spring%20Batch-6.1-6DB33F)
![Angular 22](https://img.shields.io/badge/Angular-22-DD0031?logo=angular&logoColor=white)
![PostgreSQL 18](https://img.shields.io/badge/PostgreSQL-18-4169E1?logo=postgresql&logoColor=white)
![Docker Compose](https://img.shields.io/badge/Docker%20Compose-ready-2496ED?logo=docker&logoColor=white)
![License MIT](https://img.shields.io/badge/License-MIT-green)

[**Arranque rápido**](#-arranque-rápido) · [**Formatos**](#-formatos-de-entrada) · [**Reglas**](#-reglas-de-validación) · [**API**](#-api) · [**Arquitectura**](docs/arquitectura.md) · [**Rendimiento**](docs/rendimiento.md)

</div>

---

## ✨ Qué hace

| | |
| :--- | :--- |
| 📥 **Siete formatos de entrada** | CSV (`,` `;` tabulador `\|`), JSONL, JSON como array, XML, XLSX, XLS y ancho fijo (`.txt` / `.dat`). |
| 🧠 **Un único motor de reglas** | El mismo esquema valida cualquier formato. Un CSV y un Excel con las mismas columnas dan exactamente el mismo informe. |
| 🗂️ **Esquemas versionados e inmutables** | Cada ejecución queda atada a una versión exacta. Cambiar una versión exige publicar otra. |
| ⚙️ **Asíncrono y tolerante a fallos** | La API responde `202` al instante. Un worker procesa la cola; si cae, otro retoma el trabajo. |
| 🩺 **Informes que sirven para algo** | Código, fila y columna de cada incidencia, con sugerencias cuando hay una corrección evidente. |
| ✏️ **Corrige y revalida** | Edita las filas rechazadas en el panel, revalida y compara el resultado con el original. |
| 🔒 **Seguro por defecto** | Protección XXE en XML, fórmulas de Excel rechazadas, límites de tamaño y de descompresión. |

---

## ⚡ Arranque rápido

Con Docker activo, desde la carpeta del proyecto:

```sh
docker compose up --build -d
```

Abre **http://localhost:8080**. Arrancan a la vez la API, el panel Angular, PostgreSQL y un worker de validación.

> ⚠️ **¿El puerto 8080 está ocupado?** Crea un archivo `.env` junto a `compose.yml` con `DATACLEAN_PORT=8081` y abre http://localhost:8081.

Para detener el servicio sin perder datos: `docker compose down`. Para empezar de cero, borra también el volumen: `docker compose down -v`.

| ¿Qué quieres hacer? | Dónde |
| --- | --- |
| Usar la aplicación | http://localhost:8080 |
| Leer la API | [Contrato OpenAPI](src/main/resources/static/openapi.yaml) · `GET /openapi.yaml` |
| Entender el diseño | [Arquitectura](docs/arquitectura.md) |
| Ver cifras de rendimiento | [Rendimiento y recuperación](docs/rendimiento.md) |

---

## 🗺️ Cómo funciona

```mermaid
flowchart LR
    A["📄 Archivo<br/>CSV · JSON · XML · XLSX · XLS · ancho fijo"] -->|POST /api/runs| B[("🗃️ Cola<br/>PostgreSQL")]
    B --> C["⚙️ Worker<br/>Spring Batch"]
    C --> D{{"Reglas del<br/>esquema versionado"}}
    D -->|fila válida| E["✅ Contadores"]
    D -->|fila inválida| F["🚩 Incidencias<br/>fila · columna · código"]
    F --> G["📥 Informe CSV"]
    F --> H["✏️ Corregir y revalidar"]
    H -.->|nueva ejecución vinculada| B
```

El ciclo de una ejecución:

```mermaid
sequenceDiagram
    autonumber
    participant U as Usuario
    participant API
    participant DB as PostgreSQL
    participant W as Worker
    U->>API: POST archivo + esquema + formato
    API->>DB: guarda bytes y estado QUEUED
    API-->>U: 202 Accepted + Location
    W->>DB: reclama la ejecución (bloqueo consultivo)
    W->>DB: RUNNING → valida → incidencias + resultado en una transacción
    U->>API: GET /api/runs/{id}
    API-->>U: COMPLETED + contadores
    U->>API: GET /api/runs/{id}/issues.csv
    API-->>U: informe completo
```

1. **Subes** el archivo indicando esquema, versión y formato.
2. **Un worker** lo valida fila a fila. Si el job no puede lanzarse, reintenta hasta tres veces con espera creciente antes de marcar la ejecución como fallida.
3. **Consultas** el estado, los contadores y las primeras incidencias.
4. **Descargas** el informe completo o corriges las filas rechazadas y revalidas.

---

## 🖥️ Recorrido por la interfaz

| Sección | Para qué sirve |
| --- | --- |
| **Validar archivo** | Sube el archivo, elige esquema, versión y formato, y decide si conservar las filas. |
| **Resultados** | Procesadas, válidas e inválidas, primeras incidencias y descargas. Se recuerda al recargar. |
| **Historial** | Últimas 25 ejecuciones, con filtro por estado. **Abrir** te devuelve a cualquier resultado. |
| **Esquemas** | Crea versiones con el editor visual o con JSON, y consulta las existentes. |

### 1️⃣ Guarda un esquema

En **Esquemas**, pulsa **Editar columnas visualmente** para definir tipo, obligatoriedad, unicidad, rangos, correo, valores predeterminados y, si el archivo es de ancho fijo, la posición y la longitud de cada columna. Pulsa **Guardar versión**.

> 💡 Las versiones son **inmutables**: volver a guardar la misma definición no hace nada; cambiarla exige un número de versión nuevo.

¿Tienes un archivo y no sabes qué esquema escribir? Pulsa **Crear esquema a partir del archivo** (CSV y JSONL). El panel lee la cabecera y las primeras filas, propone tipos y obligatoriedad, y tú revisas antes de guardar.

### 2️⃣ Valida un archivo

Elige el esquema y la versión en **Validar archivo** (o en **Versiones registradas**), sube el archivo y pulsa **Iniciar validación**. El formato se propone por la extensión: `.csv`, `.jsonl`, `.json`, `.xml`, `.xlsx`, `.xls` y `.dat` (ancho fijo). Los `.txt` mantienen el formato que tengas seleccionado, porque pueden ser CSV o de ancho fijo.

### 3️⃣ Lee el resultado

| Fila | Columna | Código | Sugerencia |
| :---: | --- | --- | --- |
| 2 | `id` | `TYPE` | — |
| 2 | `country` | `NOT_ALLOWED` | — |
| 3 | `name` | `REQUIRED` | Completa el campo. |

Desde ahí descargas el **CSV de incidencias** completo.

### 4️⃣ Corrige y revalida *(opcional)*

Si marcaste **Conservar filas para descarga durante 7 días**:

- Descarga las **filas válidas** y las **rechazadas** en JSONL.
- En una incidencia, pulsa **Editar valor**, elige una sugerencia o escribe el reemplazo.
- Revisa **Cambios para revalidar** y pulsa **Confirmar y revalidar**.

Se crea una ejecución vinculada en la que se revalidan **todas** las filas. Compara el recuento con el original y descarga el **archivo corregido**.

---

## 📂 Formatos de entrada

| Formato | Extensiones | Cómo se lee | Ojo con… |
| --- | --- | --- | --- |
| **CSV** | `.csv` `.txt` | UTF-8 con o sin BOM, o Windows-1252 si es lo que guardó Excel. Delimitador **coma, punto y coma, tabulador o `\|`**, detectado a partir de la cabecera. | La cabecera debe tener **todas** las columnas del esquema, sin duplicados, en cualquier orden. |
| **JSONL** | `.jsonl` | Un objeto JSON por línea. | Líneas vacías, claves repetidas o JSON mal formado **fallan la ejecución**. Las propiedades desconocidas generan `COLUMN_COUNT`. |
| **JSON** | `.json` | Un array de objetos. | Se carga entero en memoria, dentro del límite de 20 MiB. |
| **XML** | `.xml` | `<raíz><registro><campo>valor</campo>…</registro></raíz>`. | Los nombres de columna deben ser **nombres válidos de elemento XML** (sin espacios ni acentos). Las DTD y las entidades externas están deshabilitadas. |
| **XLSX** | `.xlsx` | Fila 1 = nombres de columna; se lee la hoja indicada o la primera. | Las **fórmulas** hacen fallar la ejecución: conviértelas en valores antes de subir. |
| **XLS** | `.xls` | Igual que XLSX, en el formato Excel binario antiguo. | Mismas reglas de fórmulas y cabecera que XLSX. |
| **Ancho fijo** | `.dat` `.txt` | Sin cabecera. Cada columna se lee de su **posición y longitud** declaradas en el esquema. | Todas las columnas necesitan `start` y `length`, sin solapes. Un texto que exceda el ancho declarado genera `COLUMN_COUNT`. Las posiciones cuentan **caracteres**. |

En Excel, las fechas nativas sin hora se convierten a `AAAA-MM-DD`, y los números y booleanos se leen como valores, sin importar cómo se vean en pantalla.

### Ejemplo de ancho fijo

Un esquema con `dni` en las posiciones 1–9, `nombre` en 10–49 e `importe` en 50–60:

```json
{
  "columns": [
    {"name": "dni", "type": "STRING", "required": true, "start": 1, "length": 9},
    {"name": "nombre", "type": "STRING", "start": 10, "length": 40},
    {"name": "importe", "type": "DECIMAL", "start": 50, "length": 11}
  ]
}
```

---

## 🧾 Reglas de validación

| Tipo | Admite | Ejemplo válido |
| --- | --- | --- |
| `STRING` | Cualquier texto; opcionalmente longitudes, valores permitidos y formato `EMAIL` | `Ana` |
| `INTEGER` | Enteros con signo | `-42` |
| `DECIMAL` | Decimales con punto, sin exponente | `3.14` |
| `DATE` | Fecha ISO `AAAA-MM-DD` | `2026-11-25` |
| `BOOLEAN` | `true` o `false` | `true` |

Reglas por columna:

| Propiedad | Efecto | Código |
| --- | --- | --- |
| `required` | Un campo obligatorio vacío falla; uno opcional vacío pasa. | `REQUIRED` |
| `min` / `max` | Límites inclusivos para `INTEGER` y `DECIMAL`. | `MIN` / `MAX` |
| `allowedValues` | Lista cerrada de valores. | `NOT_ALLOWED` |
| `minLength` / `maxLength` | Longitud en caracteres. | `MIN_LENGTH` / `MAX_LENGTH` |
| `format: "EMAIL"` | Sintaxis de correo en columnas `STRING`. | `FORMAT` |
| `unique: true` | No admite repetidos en la ejecución. Distingue mayúsculas. | `DUPLICATE` |
| `defaultValue` | Valor que se sugiere cuando falta un obligatorio. | — |
| `inputDecimalSeparator: ","` | Convierte `3,5` en `3.5` como sugerencia. | `TYPE` |
| `start` / `length` | Posición y longitud en ficheros de ancho fijo. | `COLUMN_COUNT` |
| `ignoreExtraColumns: true` | Columnas del archivo que no están en el esquema se omiten y se avisan, en lugar de fallar. | — |

Se registra **el primer fallo** por campo, en este orden: tipo → longitud → valor permitido → formato → rango → unicidad. Una fila con un número incorrecto de campos genera `COLUMN_COUNT`.

Ejemplo de esquema:

```json
{
  "columns": [
    {"name": "email", "type": "STRING", "required": true, "format": "EMAIL", "unique": true},
    {"name": "age", "type": "INTEGER", "min": 18, "max": 100}
  ]
}
```

### Límites

| Concepto | Valor |
| --- | --- |
| Tamaño de cada carga | 20 MiB |
| Excel descomprimido | 32 MiB y 1.000 entradas ZIP |
| Columnas por esquema | 100 |
| Cambios por revalidación | 1.000, de hasta 4.096 caracteres cada uno |
| Conservación de filas | 7 días |
| Intentos de lanzamiento | 3, con espera de 5 s y 10 s (`dataclean.launch-retry-seconds`) |

---

## 🧪 Prueba con los datos de ejemplo

El repositorio incluye un esquema y un archivo de muestra con errores intencionados:

1. En **Esquemas**, usa el contenido de [`examples/customers-v1.json`](examples/customers-v1.json) y guarda `customers` versión 1.
2. En **Validar archivo**, sube [`examples/customers.csv`](examples/customers.csv), o [`customers.jsonl`](examples/customers.jsonl) con formato JSONL.

Resultado esperado:

| Procesadas | Válidas | Inválidas | Incidencias |
| :---: | :---: | :---: | :---: |
| **4** | **2** | **2** | **4** |

---

## 🔌 API

| Método | Ruta | Qué hace |
| --- | --- | --- |
| `PUT` | `/api/schemas/{name}/versions/{version}` | Guarda una versión. `201` si es nueva, `200` si es idéntica, `409` si cambia. |
| `GET` | `/api/schemas/{name}/versions/{version}` | Devuelve una versión. |
| `GET` | `/api/schemas?prefix=&limit=` | Lista versiones registradas. |
| `POST` | `/api/runs` | Sube un archivo (`multipart`): `schemaName`, `schemaVersion`, `format`, `sheet`, `retainRecords`, `file`. Responde `202`. |
| `GET` | `/api/runs/{id}` | Estado, contadores y formato de la ejecución. |
| `GET` | `/api/runs?state=&limit=` | Historial. |
| `GET` | `/api/runs/{id}/issues?limit=` | Primeras incidencias (hasta 100). |
| `GET` | `/api/runs/{id}/issues.csv` | Informe completo (`row,column,code`). |
| `GET` | `/api/runs/{id}/records/{valid\|rejected\|corrected}.jsonl` | Filas conservadas. |
| `POST` | `/api/runs/{id}/corrections` | Crea una revalidación con las ediciones indicadas. |

El contrato completo está en [`openapi.yaml`](src/main/resources/static/openapi.yaml) y en `GET /openapi.yaml`. Los errores siguen el formato `ProblemDetail` de Spring, con el mensaje en inglés; el panel lo traduce al español.

### Con Postman

1. Importa la [colección de DataClean](postman/DataClean.postman_collection.json).
2. Define la carpeta del proyecto como [directorio de trabajo](https://learning.postman.com/latest-v-12/docs/getting-started/installation/settings/working-directory) de Postman.
3. En **3. Cargar archivo**, selecciona [`examples/customers.csv`](examples/customers.csv) en el campo `file` y confirma que `baseUrl` apunte a tu puerto.
4. Pulsa **Run collection** con 500 ms de retraso. La colección guarda el esquema, sube el archivo, espera a `COMPLETED` y comprueba informe, historial y vista previa.

---

## 🛠️ Desarrollo

**Requisitos:** JDK 27, Maven, Node.js 24 y Docker activo (los tests de integración usan Testcontainers).

```sh
mvn verify                    # tests unitarios y de integración
cd frontend && npm test       # tests del panel (Vitest)
```

Ejecutar la API fuera de Docker, contra un PostgreSQL propio:

```sh
DB_URL=jdbc:postgresql://localhost:5432/dataclean DB_USER=dataclean DB_PASSWORD=dataclean mvn spring-boot:run
```

Editar la interfaz con recarga en caliente. Arranca primero la API en el puerto 8080:

```sh
cd frontend
npm ci
npm start                     # http://localhost:4200, reenvía /api a Spring Boot
```

### Estructura

```
src/main/java/dev/dataclean/
├── api/        Controladores REST y traducción de errores
├── engine/     Lectores de cada formato y motor de reglas (sin HTTP, sin base de datos)
├── run/        Cola, ejecución con Spring Batch, correcciones y retención
└── schema/     Definición de esquemas, validada al crearse
frontend/src/   Panel Angular: dashboard, draft (borradores), messages (traducciones)
docs/           Arquitectura y rendimiento
```

Consulta la [arquitectura](docs/arquitectura.md) para el ciclo de ejecución, las decisiones de diseño y los límites conocidos.

---

## 📈 Salud y rendimiento

- `/actuator/health`: estado de la aplicación y sus dependencias.
- `/actuator/metrics/dataclean.queue.runs` y `/actuator/metrics/dataclean.queue.oldest.seconds`: tamaño y antigüedad de la cola por estado (`?tag=state:QUEUED`).
- En las pruebas locales, el último intento de procesamiento de **250.000 filas** tardó unos **0,54 s** (≈ **465.000 filas/s**). El detalle, incluida la prueba de recuperación con un worker interrumpido, está en [docs/rendimiento.md](docs/rendimiento.md).

Benchmark sintético:

```sh
node scripts/benchmark.mjs http://127.0.0.1:8080 250000
```

Prueba de recuperación, en una instancia **desechable**: el script interrumpe al worker que procesa el archivo y compara el SHA-256 del informe con el de una ejecución normal.

```powershell
$env:DATACLEAN_PORT='18084'
docker compose -p dataclean-bench-review up -d --build --scale worker=2
node scripts/benchmark.mjs http://127.0.0.1:18084 250000 dataclean-bench-review
docker compose -p dataclean-bench-review down -v
```

---

## 🩹 Problemas frecuentes

| Síntoma | Causa | Solución |
| --- | --- | --- |
| *"Esa versión del esquema no está registrada"* | La versión que usas no está guardada. | Guárdala en **Esquemas** o elígela en **Versiones registradas**. Los nombres distinguen mayúsculas. |
| *"Esa versión ya existe con otra definición"* | Las versiones son inmutables. | Guarda la definición modificada con **otra versión** (por ejemplo, 2). |
| *"La cabecera no coincide con el esquema"* | Faltan columnas o sobran, o el archivo no es el esperado. | Lee el mensaje: indica las columnas que faltan y las que sobran. |
| *"Hay una fórmula en la fila N"* | El Excel contiene fórmulas. | Pega los valores especiales (**Pegado especial → Valores**) y vuelve a subir. |
| *"El formato de ancho fijo necesita posición y longitud"* | El esquema no declara `start` y `length` en todas las columnas. | Define las posiciones en el editor visual o en el JSON. |
| *"Los ficheros XML necesitan nombres válidos"* | Hay columnas con espacios o acentos. | Usa nombres de elemento XML válidos, o sube el archivo en otro formato. |
| La página no carga en el puerto 8080 | Otro proceso ocupa el puerto. | Usa `DATACLEAN_PORT=8081` en `.env`. |
| No aparecen filas para descargar | No activaste **Conservar filas** o pasaron 7 días. | Vuelve a enviar el archivo con la opción activa. |

---

## 🧱 Stack técnico

| Componente | Versión | Papel |
| --- | --- | --- |
| Java | 27 | Lenguaje del backend |
| Spring Boot | 4.2.0 | API, configuración y actuator |
| Spring Batch | 6.1.0 | Procesamiento por lotes del worker |
| PostgreSQL | 18.7 | Cola, esquemas, incidencias y metadatos de Batch |
| Flyway | 13.13.0 | Migraciones de base de datos |
| Apache POI | 6.0.0 | Lectura de Excel (XLSX y XLS) |
| Testcontainers | 2.0.5 | Tests de integración contra PostgreSQL real |
| Angular | 22.3.0 | Panel de validación |
| Vitest | 5 | Tests del panel |

---

## 🗺️ Límites conocidos

- **Solo validación.** DataClean lee y valida; no genera ficheros de salida.
- **JSON como array** se carga entero en memoria; para archivos grandes, usa JSONL.
- **XML** solo admite el diseño de un elemento por registro y un elemento por campo.
- **Ancho fijo** cuenta caracteres, no bytes: en ficheros UTF-8 con caracteres multibyte, las posiciones pueden desplazarse. Los ficheros legacy suelen venir en Windows-1252, donde no ocurre.
- Los **esquemas de ancho fijo** no pueden inferirse automáticamente; define las columnas a mano.

---

## 📄 Licencia

Distribuido bajo licencia MIT. Consulta el archivo [LICENSE](../LICENSE) del repositorio.
