<div align="center">

  <img src="docs/fullstack-portada.png" alt="FULLSTACK · Procesamiento de datos y consolas de operación. Flujo de entrada, proceso y resultado." width="100%" />

  <h1>FULLSTACK · Procesamiento de Datos y Consolas de Operación</h1>
  <p><strong>Flujo completo de entrada, validación, procesamiento por lotes y observabilidad en tiempo real.</strong></p>

  <p>
    <a href="https://angular.dev/"><img src="https://img.shields.io/badge/Angular-DD0031?style=for-the-badge&logo=angular&logoColor=white" alt="Angular" /></a>
    <a href="https://www.java.com/"><img src="https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java" /></a>
    <a href="https://spring.io/projects/spring-boot"><img src="https://img.shields.io/badge/Spring_Boot-6DB33F?style=for-the-badge&logo=spring-boot&logoColor=white" alt="Spring Boot" /></a>
    <a href="https://spring.io/projects/spring-batch"><img src="https://img.shields.io/badge/Spring_Batch-6DB33F?style=for-the-badge&logo=spring&logoColor=white" alt="Spring Batch" /></a>
    <a href="https://www.postgresql.org/"><img src="https://img.shields.io/badge/PostgreSQL-4169E1?style=for-the-badge&logo=postgresql&logoColor=white" alt="PostgreSQL" /></a>
    <a href="https://www.docker.com/"><img src="https://img.shields.io/badge/Docker_Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white" alt="Docker" /></a>
    <a href="LICENSE"><img src="https://img.shields.io/badge/Licencia-MIT-blue?style=for-the-badge" alt="Licencia MIT" /></a>
  </p>

  <p>
    <a href="#-ecosistema-de-aplicaciones">Aplicaciones</a> •
    <a href="#%EF%B8%8F-arquitectura-y-flujo-de-datos">Arquitectura</a> •
    <a href="#-estructura-del-repositorio">Estructura</a> •
    <a href="#-despliegue-rápido-en-local">Arranque Local</a>
  </p>

</div>

---

## 🎯 Propósito del Repositorio

**FULLSTACK** es un monorepo de ingeniería diseñado para resolver problemas reales de **ingesta de datos, validación de esquemas y procesamiento masivo por lotes (Batch)**. Ambos proyectos comparten una filosofía común: **transparencia operativa**. El usuario no solo ejecuta procesos en segundo plano, sino que dispone de consolas interactivas en Angular para auditar cada fila, diagnosticar errores, comparar rendimiento y gestionar el ciclo de vida completo del dato.

---

## 🚀 Ecosistema de Aplicaciones

| Proyecto | Dominio | Capacidades Clave | Stack Principal | Puerto Web |
| :--- | :--- | :--- | :--- | :---: |
| [**DataClean**](DataClean/README.md) | Calidad y Gobernanza del Dato | Ingesta de ficheros, validación dinámica por esquema, edición in-situ de incidencias y revalidación instantánea. | Angular, Spring Boot, PostgreSQL | `8080` |
| [**NominaRix**](NominaRix/README.md) | Procesamiento Batch y Rendimiento | Ejecución de lotes de nóminas, comparativa **Secuencial vs. Paralelo**, auditoría histórica, exportación de informes y métricas. | Angular, Spring Batch, PostgreSQL, Grafana | `4200` |

### 🔍 [DataClean](DataClean/README.md) · Motor de Validación y Saneamiento

> *Convierte ficheros crudos con errores en datasets listos para producción sin abandonar el navegador.*

* **Validación Granular:** Aplica reglas de negocio y tipado estricto detectando incidencias exactas por **fila y campo**.
* **Consola de Remediación:** Visualiza los registros corruptos, edita los valores directamente desde la interfaz web y lanza una nueva pasada de validación.
* **Modo Sandbox Integrado:** Incluye un dataset de muestra listo para ejecutarse con un clic y recorrer todo el flujo *Ingesta* $\rightarrow$ *Diagnóstico* $\rightarrow$ *Corrección* $\rightarrow$ *Exportación*.

### ⚙️ [NominaRix](NominaRix/README.md) · Procesamiento Batch de Nóminas

> *Orquestación de tareas pesadas con control total sobre la concurrencia y observabilidad de métricas.*

* **Benchmarking Secuencial vs. Paralelo:** Ejecuta un mismo lote bajo distintos modelos de concurrencia en **Spring Batch** para medir tiempos de respuesta y *throughput*.
* **Trazabilidad e Historial:** Persistencia completa de cada *Job Execution*, permitiendo auditar estados, reprocesar lotes fallidos y descargar los informes resultantes.
* **Observabilidad Lista para Producción:** Integración con **Spring Boot Actuator** y **Grafana** para monitorizar la salud y rendimiento del sistema.

---

## 🏗️ Arquitectura y Flujo de Datos

Cada proyecto mantiene su propia topología independiente y contenerizada, adaptada a su carga de trabajo específica:

### 1. Arquitectura de DataClean (Validación Interactiva en Tiempo Real)

En **DataClean**, el flujo es síncrono e interactivo: el usuario carga un fichero o edita celdas directamente en la consola, y el motor de reglas devuelve el diagnóstico fila por fila.

```mermaid
flowchart LR
    subgraph Cliente ["Capa de Presentación (:8080)"]
        UI["Consola Web<br/>(Angular)"]
    end

    subgraph Backend ["Capa de Procesamiento (Spring Boot)"]
        API["REST API<br/>(Ingesta y Edición)"]
        VAL["Motor de Validación<br/>por Esquema"]
        API <--> VAL
    end

    subgraph Datos ["Persistencia"]
        DB[("PostgreSQL<br/>(Filas e Incidencias)")]
    end

    UI <-->|"Ficheros / JSON (HTTP)"| API
    VAL <-->|"Lectura / Escritura / Estado"| DB
```

### 2. Arquitectura de NominaRix (Procesamiento Batch y Observabilidad)

En **NominaRix**, la consola de Angular (`:4200`) se desacopla de la API (`:8080`) para orquestar *Jobs* de **Spring Batch** (secuenciales o paralelos), exponiendo métricas en tiempo real hacia **Grafana**.

```mermaid
flowchart LR
    subgraph Cliente ["Capa de Presentación (:4200)"]
        UI["Consola de Lotes<br/>(Angular)"]
    end

    subgraph Backend ["Capa de Procesamiento (:8080)"]
        API["REST API<br/>(Spring Boot)"]
        BATCH["Motor Batch<br/>(Spring Batch: Secuencial / Paralelo)"]
        API <--> BATCH
    end

    subgraph Infra ["Persistencia y Observabilidad"]
        DB[("PostgreSQL<br/>(Job Repository e Informes)")]
        GRAF["Actuator / Grafana<br/>(Métricas y Rendimiento)"]
    end

    UI <-->|"Control de Lotes / Informes"| API
    BATCH <-->|"Lectura / Escritura / Estado"| DB
    API -.->|"Métricas & Health"| GRAF
```

---

## 📂 Estructura del Repositorio

```text
FULLSTACK/
├── DataClean/                 # Aplicación de validación y limpieza de datos
│   ├── backend/               # API REST y motor de reglas en Java / Spring Boot
│   ├── frontend/              # Interfaz operativa en Angular
│   └── docker-compose.yml     # Orquestación aislada de DataClean
├── NominaRix/                 # Aplicación de procesamiento batch de nóminas
│   ├── backend/               # Jobs de Spring Batch y endpoints de control
│   ├── frontend/              # Panel de ejecución, comparativa e historial
│   ├── .env.example           # Plantilla de variables de entorno y credenciales
│   └── docker-compose.yml     # Orquestación con PostgreSQL y Grafana
├── docs/                      # Recursos gráficos y documentación visual
└── LICENSE                    # Licencia MIT
```

---

## ⚡ Despliegue Rápido en Local

### Prerrequisitos

* [Docker Engine](https://docs.docker.com/get-docker/) y **Docker Compose v2** activos en tu máquina.
* Git instalado para clonar el repositorio.

### 1. Clonar el repositorio

```bash
git clone https://github.com/xilefvm/FULLSTACK.git
cd FULLSTACK
```

### 2. Elegir y levantar un proyecto

<details open>
<summary><strong>🟢 Opción A: Arrancar DataClean</strong> · <code>http://localhost:8080</code></summary>

<br />

```bash
cd DataClean
docker compose up --build -d
```

1. Abre tu navegador en **`http://localhost:8080`**.
2. En la consola principal, haz clic en **Ejecutar ejemplo** para cargar el fichero de muestra, inspeccionar las filas válidas, corregir las incidencias detectadas y revalidar.

</details>

<details>
<summary><strong>🔵 Opción B: Arrancar NominaRix</strong> · <code>http://localhost:4200</code></summary>

<br />

```bash
cd NominaRix
cp .env.example .env
```

1. Edita el archivo `.env` recién creado y define tus contraseñas locales para `POSTGRES_PASSWORD` y `GRAFANA_PASSWORD`.
2. Levanta los contenedores:
   ```bash
   docker compose up --build -d
   ```
3. Verifica que el backend esté listo comprobando el endpoint de salud:
   ```bash
   curl http://localhost:8080/actuator/health
   ```
4. Accede a la consola en **`http://localhost:4200`** y lanza un lote de nóminas con datos de prueba para comparar el rendimiento secuencial frente al paralelo.

</details>

> [!IMPORTANT]
> **Ejecución simultánea:** Tanto *DataClean* como la API de *NominaRix* utilizan el puerto `8080` por defecto. Si deseas ejecutar ambos proyectos al mismo tiempo, modifica la variable `DATACLEAN_PORT` (en DataClean) o `BACKEND_PORT` (en el `.env` de NominaRix) antes de ejecutar `docker compose up`.

---

## 🛠️ Limpieza del Entorno

Para detener los servicios y eliminar los contenedores y volúmenes creados en cualquiera de los dos proyectos:

```bash
docker compose down -v
```

---

<p align="center">
  Desarrollado con dedicación por <strong>Fèlix</strong> · Distribuido bajo <a href="LICENSE">Licencia MIT</a>
</p>
