<div align="center">

<img src="docs/img/banner.svg" alt="DataClean: valida ficheros por lotes contra esquemas versionados" width="100%">

**Sube un fichero. Recibe un identificador. Sabe en segundos qué filas son válidas, cuáles no y por qué.**

![Java 27](https://img.shields.io/badge/Java-27-f89820?logo=openjdk&logoColor=white)
![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F?logo=springboot&logoColor=white)
![Spring Batch 6.1](https://img.shields.io/badge/Spring%20Batch-6.1-6DB33F)
![Angular 22](https://img.shields.io/badge/Angular-22-DD0031?logo=angular&logoColor=white)
![PostgreSQL 18](https://img.shields.io/badge/PostgreSQL-18-4169E1?logo=postgresql&logoColor=white)
![Docker Compose](https://img.shields.io/badge/Docker%20Compose-listo-2496ED?logo=docker&logoColor=white)
![Licencia MIT](https://img.shields.io/badge/Licencia-MIT-22c55e)

**[Arranque](#-arranque-en-60-segundos) · [Formatos](#-siete-formatos-un-solo-motor) · [Reglas](#-reglas-de-validación) · [API](#-api) · [Arquitectura](docs/arquitectura.md) · [Rendimiento](docs/rendimiento.md)**

</div>

---

## 🎯 ¿Qué resuelve?

Cuando llega un fichero de un cliente, de RR. HH. o de un ERP antiguo, la pregunta es siempre la misma: **¿se puede cargar?** DataClean responde con un informe exacto, fila a fila, sin bloquear la API mientras trabaja.

<table>
<tr>
<td width="33%" valign="top">

### 📥 Entra cualquier formato
CSV con `,` `;` `\t` o `|`, JSONL, JSON, XML, XLSX, XLS y ancho fijo. Un único motor de reglas para todos.

</td>
<td width="33%" valign="top">

### 🚩 Dice dónde y por qué
Cada incidencia lleva **fila, columna y código**. Cuando hay una corrección evidente, la propone.

</td>
<td width="33%" valign="top">

### ✏️ Corrige y revalida
Edita las filas rechazadas en el panel, revalida todo el fichero y compara el resultado con el original.

</td>
</tr>
<tr>
<td width="33%" valign="top">

### 🗂️ Esquemas inmutables
Cada ejecución queda atada a una versión exacta. Lo que se validó hoy se puede volver a demostrar mañana.

</td>
<td width="33%" valign="top">

### ⚙️ Asíncrono y resistente
La API responde `202` al instante. Un worker procesa la cola, reintenta si el arranque falla y, si cae, otro retoma el trabajo.

</td>
<td width="33%" valign="top">

### 🔒 Seguro por defecto
Sin DTD ni entidades externas en XML, fórmulas de Excel rechazadas, límites de tamaño y de descompresión, y SQL parametrizado.

</td>
</tr>
</table>

> [!IMPORTANT]
> DataClean **no tiene autenticación**. Está pensado para un entorno de confianza, como una red interna o un equipo de desarrollo. El puerto se publica solo en `127.0.0.1` en Docker Compose.

---

## 🚀 Arranque en 60 segundos

Necesitas **Docker** activo. Desde la carpeta del proyecto, crea tu archivo de configuración y define una contraseña:

```sh
cp .env.example .env        # en PowerShell: Copy-Item .env.example .env
# edita .env y cambia DATACLEAN_PASSWORD (mínimo 12 caracteres)
docker compose up --build -d
```

Abre **http://localhost:8080**. El navegador pedirá usuario y contraseña (`DATACLEAN_USER`, `admin` por defecto). Arrancan a la vez la API, el panel, PostgreSQL y un worker de validación.

Pulsa **Ejecutar ejemplo** en el panel y verás el resultado de inmediato: 4 filas, 2 inválidas y 4 incidencias.

> [!IMPORTANT]
> **Seguridad.** La API no arranca sin `DATACLEAN_PASSWORD`: no hay contraseña por defecto. Hay tres roles: **ADMIN** (todo, incluidos los esquemas), **UPLOADER** (sube archivos y correcciones) y **VIEWER** (solo lectura). Las cuentas de carga y de lectura son opcionales: `DATACLEAN_UPLOADER_USER` / `DATACLEAN_UPLOADER_PASSWORD` y `DATACLEAN_VIEWER_USER` / `DATACLEAN_VIEWER_PASSWORD`. Las escrituras (`PUT`, `POST`, `PATCH`, `DELETE`) exigen la cabecera `X-Requested-With`, que el panel envía sola. Cada cliente tiene un límite de peticiones por minuto (`DATACLEAN_RATE_LIMIT_PER_MINUTE`, 300 por defecto) y recibe `429` si lo supera. Detrás de un proxy, todos sus clientes comparten el límite.

> [!TIP]
> ¿El puerto 8080 está ocupado? Define `DATACLEAN_PORT=8081` en `.env`.
>
> ¿Quieres más workers? `docker compose up --build -d --scale worker=2`.

Para parar sin perder datos: `docker compose down`. Para empezar de cero: `docker compose down -v`.

---

## 🗺️ Cómo funciona

```mermaid
flowchart LR
    A["📄 Fichero<br/>CSV · JSON · XML · XLSX · XLS · ancho fijo"] -->|POST /api/runs| B[("🗃️ Cola<br/>PostgreSQL")]
    B --> C["⚙️ Worker<br/>Spring Batch"]
    C --> D{{"Reglas del<br/>esquema versionado"}}
    D -->|fila válida| E["✅ Contadores"]
    D -->|fila inválida| F["🚩 Incidencias<br/>fila · columna · código"]
    F --> G["📥 Informe CSV"]
    F --> H["✏️ Corregir y revalidar"]
    H -.->|ejecución vinculada| B
```

<details>
<summary><b>Ver el ciclo completo de una ejecución</b></summary>

```mermaid
sequenceDiagram
    autonumber
    participant U as Usuario
    participant API
    participant DB as PostgreSQL
    participant W as Worker
    U->>API: POST fichero + esquema + formato
    API->>DB: guarda bytes y estado QUEUED
    API-->>U: 202 Accepted + Location
    W->>DB: reclama la ejecución (bloqueo consultivo)
    W->>DB: RUNNING → valida → incidencias y resultado en una transacción
    U->>API: GET /api/runs/{id}
    API-->>U: COMPLETED + contadores
    U->>API: GET /api/runs/{id}/issues.csv
    API-->>U: informe completo
```

Si el job no puede lanzarse, la ejecución vuelve a la cola con espera creciente (5 s, luego 10 s). Tras tres intentos fallidos pasa a **fallida**, para que nunca bloquee al resto.

</details>

---

## 📂 Siete formatos, un solo motor

| Formato | Extensiones | Cómo se lee | Cuidado con… |
| :--- | :---: | :--- | :--- |
| **CSV** | `.csv` `.txt` | Delimitador `,` `;` tabulador o `\|`, detectado por la cabecera. UTF-8 o Windows-1252. | La cabecera debe contener **todas** las columnas del esquema. |
| **JSONL** | `.jsonl` | Un objeto JSON por línea. | Las líneas vacías o el JSON mal formado **fallan la ejecución**. |
| **JSON** | `.json` | Un array de objetos. | Se carga entero en memoria (límite de 20 MiB). |
| **XML** | `.xml` | Un elemento por registro, un elemento por campo. | Los nombres de columna deben ser nombres válidos de elemento XML. |
| **XLSX** | `.xlsx` | Fila 1 = cabecera. Hoja indicada o la primera. | Las **fórmulas** hacen fallar la ejecución: pega los valores antes de subir. |
| **XLS** | `.xls` | Igual que XLSX, en el formato binario antiguo. | Mismas reglas que XLSX. |
| **Ancho fijo** | `.dat` `.txt` | Sin cabecera. Cada columna en su posición y longitud. | Todas las columnas necesitan `start` y `length`, sin solapes. |

<details>
<summary><b>Ejemplos de estructura por formato</b></summary>

**XML**

```xml
<clientes>
  <cliente><id>1</id><name>Ana</name></cliente>
  <cliente><id>x</id><name>Luis</name></cliente>
</clientes>
```

**Ancho fijo** con un esquema que declara `dni` en 1–9, `nombre` en 10–49 e `importe` en 50–60:

```text
12345678AANA LOPEZ                                   1250.50
87654321BLUIS PEREZ                                   12O.00
```

**JSON**

```json
[
  {"id": 1, "name": "Ana"},
  {"id": "x", "name": "Luis"}
]
```

</details>

En Excel, las fechas sin hora se convierten a `AAAA-MM-DD`, y los números y booleanos se leen como valores, sin importar su formato visual.

---

## 🧾 Reglas de validación

<table>
<tr><th>Tipo</th><th>Acepta</th><th>Ejemplo</th></tr>
<tr><td><code>STRING</code></td><td>Cualquier texto</td><td><code>Ana</code></td></tr>
<tr><td><code>INTEGER</code></td><td>Enteros con signo</td><td><code>-42</code></td></tr>
<tr><td><code>DECIMAL</code></td><td>Decimal con punto, sin exponente</td><td><code>3.14</code></td></tr>
<tr><td><code>DATE</code></td><td>ISO <code>AAAA-MM-DD</code></td><td><code>2026-11-25</code></td></tr>
<tr><td><code>BOOLEAN</code></td><td><code>true</code> o <code>false</code></td><td><code>true</code></td></tr>
</table>

| Propiedad | Efecto | Código |
| :--- | :--- | :---: |
| `required` | Un obligatorio vacío falla | `REQUIRED` |
| `min` / `max` | Límites inclusivos en numéricos | `MIN` / `MAX` |
| `allowedValues` | Lista cerrada | `NOT_ALLOWED` |
| `minLength` / `maxLength` | Longitud en caracteres | `MIN_LENGTH` / `MAX_LENGTH` |
| `format: "EMAIL"` | Sintaxis de correo | `FORMAT` |
| `unique: true` | Sin repetidos en la ejecución | `DUPLICATE` |
| `start` / `length` | Posición en ancho fijo | `COLUMN_COUNT` |
| `ignoreExtraColumns: true` | Omite y avisa de columnas extra, en lugar de fallar | — |

> [!NOTE]
> Se registra **el primer fallo** de cada campo, en este orden: tipo → longitud → valor permitido → formato → rango → unicidad. Una fila con un número de campos incorrecto genera `COLUMN_COUNT`.

<details>
<summary><b>Límites de la plataforma</b></summary>

| Concepto | Valor |
| :--- | :--- |
| Tamaño de cada carga | 20 MiB |
| Excel descomprimido | 32 MiB y 1.000 entradas ZIP |
| Columnas por esquema | 100 |
| Ediciones por revalidación | 1.000 (4.096 caracteres cada una) |
| Conservación de filas | 7 días |
| Intentos de lanzamiento | 3 (espera de 5 s y 10 s) |

</details>

### 🔗 Reglas entre columnas

Una fila puede tener reglas que comparan varias columnas. Se declaran en `rules`, con un máximo de 20 por esquema:

| Regla | Qué comprueba | Incidencia |
| :--- | :--- | :---: |
| `ORDER` | `before` no es posterior a `after`. Fechas, enteros o decimales del mismo tipo. | `ORDER_VIOLATED` en `after` |
| `SUM` | `total` es igual a la suma de `parts` (de 1 a 20 columnas numéricas). | `SUM_MISMATCH` en `total` |

```json
{
  "columns": [
    {"name": "start", "type": "DATE", "required": true},
    {"name": "end", "type": "DATE"},
    {"name": "net", "type": "DECIMAL"}, {"name": "tax", "type": "DECIMAL"},
    {"name": "gross", "type": "DECIMAL"}
  ],
  "rules": [
    {"type": "ORDER", "before": "start", "after": "end"},
    {"type": "SUM", "total": "gross", "parts": ["net", "tax"]}
  ]
}
```

Una regla se omite en una fila si alguna celda está vacía o ya falla su propia regla de columna, así que cada problema se marca una sola vez. Las reglas se validan al guardar el esquema: columnas inexistentes o tipos incompatibles dan `400`. El editor visual todavía no las muestra; se definen en el JSON.

---

## 🖥️ La interfaz

| Sección | Para qué |
| :--- | :--- |
| **Validar archivo** | Sube el fichero, elige esquema, versión y formato. El formato se propone por la extensión. |
| **Resultados** | Contadores, primeras incidencias y descargas. |
| **Historial** | Últimas 25 ejecuciones, con filtro por estado. |
| **Esquemas** | Editor visual o JSON, y versiones registradas. |

### El flujo completo

1. **Guarda un esquema** en *Esquemas*, con el editor visual. ¿No sabes qué poner? Pulsa **Crear esquema a partir del archivo** (CSV y JSONL).
2. **Valida** en *Validar archivo*. Pulsa **Iniciar validación**. Si envías un archivo idéntico con el mismo esquema, versión, formato, hoja y opción de conservar filas, no se vuelve a validar: se muestra el resultado anterior (la API responde `200` en lugar de `202`). Una ejecución fallida no se reutiliza, así que puedes reenviar el archivo después de corregirlo.
3. **Lee** el resultado: contadores, incidencias y el CSV completo.
4. **Corrige** (opcional): activa *Conservar filas*, edita una incidencia con **Editar valor**, revisa los cambios y pulsa **Confirmar y revalidar**. Se crea una ejecución vinculada en la que se revalidan **todas** las filas, y puedes descargar el archivo corregido.

> [!TIP]
> Las versiones son **inmutables**. Guardar la misma definición no hace nada; cambiarla exige un número de versión nuevo.

---

## 🧪 Pruébalo con el ejemplo

El repositorio trae un esquema y un fichero con errores a propósito:

| Fichero | Qué es |
| :--- | :--- |
| [`examples/customers-v1.json`](examples/customers-v1.json) | Esquema `customers` v1 |
| [`examples/customers.csv`](examples/customers.csv) | Muestra en CSV |
| [`examples/customers.jsonl`](examples/customers.jsonl) | La misma muestra en JSONL |

Resultado esperado:

| Procesadas | Válidas | Inválidas | Incidencias |
| :---: | :---: | :---: | :---: |
| **4** | **2** | **2** | **4** |

---

## 🔌 API

| Método | Ruta | Qué hace |
| :---: | :--- | :--- |
| `PUT` | `/api/schemas/{name}/versions/{version}` | Guarda una versión · `201` nueva · `200` idéntica · `409` si cambia |
| `GET` | `/api/schemas/{name}/versions/{version}` | Devuelve una versión |
| `GET` | `/api/schemas?prefix=&limit=` | Lista versiones |
| `POST` | `/api/runs` | Sube un fichero (`multipart`) · responde `202` |
| `GET` | `/api/runs/{id}` | Estado y contadores |
| `GET` | `/api/runs?state=&limit=` | Historial |
| `GET` | `/api/runs/{id}/issues?limit=` | Primeras incidencias (hasta 100) |
| `GET` | `/api/runs/{id}/issues.csv` | Informe completo |
| `GET` | `/api/runs/{id}/records/{valid\|rejected\|corrected}.jsonl` | Filas conservadas |
| `POST` | `/api/runs/{id}/corrections` | Crea una revalidación |

El contrato completo está en [`openapi.yaml`](src/main/resources/static/openapi.yaml), también disponible en `GET /openapi.yaml`. Los errores siguen el formato `ProblemDetail` de Spring.

<details>
<summary><b>Probar con Postman</b></summary>

1. Importa la [colección de DataClean](postman/DataClean.postman_collection.json).
2. Define la carpeta del proyecto como [directorio de trabajo](https://learning.postman.com/latest-v-12/docs/getting-started/installation/settings/working-directory).
3. En **3. Cargar archivo**, selecciona [`examples/customers.csv`](examples/customers.csv) y confirma `baseUrl`.
4. Pulsa **Run collection** con 500 ms de retraso. La colección guarda el esquema, sube el fichero, espera a `COMPLETED` y comprueba informe, historial y vista previa.

</details>

---

## 📈 Rendimiento

En las pruebas locales, el último intento de procesamiento de **250.000 filas** tardó unos **0,54 s**, alrededor de **465.000 filas/s**. La prueba de recuperación interrumpe a un worker a mitad de un fichero: el otro termina el trabajo y el informe mantiene el mismo SHA-256. El detalle está en [docs/rendimiento.md](docs/rendimiento.md).

Métricas en vivo:

- `/actuator/health`: estado de la aplicación y sus dependencias.
- `/actuator/metrics/dataclean.queue.runs`: tamaño de la cola por estado (`?tag=state:QUEUED`).
- `/actuator/metrics/dataclean.queue.oldest.seconds`: antigüedad de lo que espera.

<details>
<summary><b>Reproducir el benchmark</b></summary>

```sh
node scripts/benchmark.mjs http://127.0.0.1:8080 250000
```

Prueba de recuperación, en una instancia **desechable**:

```powershell
$env:DATACLEAN_PORT='18084'
docker compose -p dataclean-bench-review up -d --build --scale worker=2
node scripts/benchmark.mjs http://127.0.0.1:18084 250000 dataclean-bench-review
docker compose -p dataclean-bench-review down -v
```

</details>

---

## 🛠️ Desarrollo

**Requisitos:** JDK 27, Maven, Node.js 24 y Docker (los tests de integración levantan PostgreSQL con Testcontainers).

```sh
mvn verify              # tests unitarios y de integración
cd frontend && npm test # tests del panel (Vitest)
```

Las pruebas end-to-end usan un navegador real y necesitan la API en marcha, por ejemplo con Docker Compose y `DATACLEAN_PASSWORD` definida:

```sh
E2E_PASSWORD="tu-contraseña" E2E_BASE_URL=http://127.0.0.1:8080 npm --prefix frontend run e2e
```

<details>
<summary><b>Ejecutar fuera de Docker</b></summary>

Con un PostgreSQL propio:

```sh
DB_URL=jdbc:postgresql://localhost:5432/dataclean DB_USER=dataclean DB_PASSWORD=dataclean mvn spring-boot:run
```

Para editar el panel con recarga en caliente, arranca primero la API en el puerto 8080:

```sh
cd frontend
npm ci
npm start   # http://localhost:4200, reenvía /api a Spring Boot
```

</details>

### Mapa del código

```
src/main/java/dev/dataclean/
├── api/      Controladores REST y traducción de errores
├── engine/   Lectores de cada formato y motor de reglas (sin HTTP ni base de datos)
├── run/      Cola, ejecución con Spring Batch, correcciones y retención
└── schema/   Definición de esquemas, validada al crearse
frontend/src/ Panel Angular: dashboard, draft (borradores), messages (traducciones)
docs/         Arquitectura y rendimiento
```

Para el diseño completo, consulta [docs/arquitectura.md](docs/arquitectura.md).

---

## 🩹 Problemas frecuentes

<details>
<summary><b>"Esa versión del esquema no está registrada"</b></summary>

Guarda la versión en **Esquemas** o elígela en **Versiones registradas**. Los nombres distinguen mayúsculas.

</details>

<details>
<summary><b>"Esa versión ya existe con otra definición"</b></summary>

Las versiones son inmutables. Guarda tu cambio con **otra versión**, por ejemplo la 2.

</details>

<details>
<summary><b>"La cabecera no coincide con el esquema"</b></summary>

El mensaje indica qué columnas faltan y cuáles sobran. Corrige la cabecera del fichero o el esquema.

</details>

<details>
<summary><b>"Hay una fórmula en la fila N"</b></summary>

Pega los valores en Excel (**Pegado especial → Valores**) y vuelve a subir el fichero.

</details>

<details>
<summary><b>"El formato de ancho fijo necesita posición y longitud"</b></summary>

Cada columna debe declarar `start` y `length`. Defínelas en el editor visual o en el JSON.

</details>

<details>
<summary><b>"Los ficheros XML necesitan nombres válidos"</b></summary>

Usa nombres de elemento XML: sin espacios ni acentos. O sube el fichero en otro formato.

</details>

<details>
<summary><b>El puerto 8080 no responde o no hay filas para descargar</b></summary>

Para el puerto, usa `DATACLEAN_PORT=8081` en `.env`. Para las filas, activa **Conservar filas** antes de subir; se borran a los 7 días.

</details>

---

## 🧱 Stack

| Capa | Tecnología | Versión |
| :--- | :--- | :---: |
| Lenguaje | Java | 27 |
| API y configuración | Spring Boot | 4.2.0 |
| Procesamiento por lotes | Spring Batch | 6.1.0 |
| Base de datos | PostgreSQL | 18.7 |
| Migraciones | Flyway | 13.13.0 |
| Excel | Apache POI | 6.0.0 |
| Tests de integración | Testcontainers | 2.0.5 |
| Panel | Angular | 22.3.0 |
| Tests del panel | Vitest | 5 |

---

## ⚠️ Límites conocidos

- **Solo validación.** DataClean lee y valida; no genera ficheros de salida.
- **Sin autenticación.** Pensado para un entorno de confianza.
- **JSON** se carga entero en memoria. Para ficheros grandes, usa JSONL.
- **XML** solo admite el diseño de un elemento por registro y un elemento por campo.
- **Ancho fijo** cuenta caracteres, no bytes. Con UTF-8 multibyte las posiciones pueden desplazarse; los ficheros legacy suelen venir en Windows-1252, donde no pasa.
- Los **esquemas de ancho fijo** no se infieren automáticamente.

---

## 📄 Licencia

Distribuido bajo licencia **MIT**. Consulta el archivo [LICENSE](../LICENSE) del repositorio.
