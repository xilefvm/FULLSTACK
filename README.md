<div align="center">

  <img src="docs/fullstack-portada.png" alt="FULLSTACK · Procesamiento de datos y consolas de operación" width="100%" />

  # FULLSTACK · Data Processing & Operations Suite
  **Plataformas empresariales de validación, procesamiento batch y observabilidad en tiempo real.**

  [![Angular](https://img.shields.io/badge/Frontend-Angular-DD0031?style=for-the-badge&logo=angular&logoColor=white)](https://angular.dev/)
  [![Java](https://img.shields.io/badge/Backend-Java_21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://openjdk.org/)
  [![Spring Boot](https://img.shields.io/badge/Framework-Spring_Boot_&_Batch-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)](https://spring.io/)
  [![PostgreSQL](https://img.shields.io/badge/Database-PostgreSQL-4169E1?style=for-the-badge&logo=postgresql&logoColor=white)](https://www.postgresql.org/)
  [![Docker](https://img.shields.io/badge/Infra-Docker_Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white)](https://www.docker.com/)
  [![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg?style=for-the-badge)](LICENSE)

  [Explorar DataClean](#-dataclean--motor-de-validación-y-saneamiento) •
  [Explorar NominaRix](#-nominarix--procesamiento-batch-de-nóminas) •
  [Arquitectura](#-arquitectura-y-flujo-de-datos) •
  [Despliegue Local](#-despliegue-rápido-en-local)

</div>

---

## 🎯 Propósito del Repositorio

**FULLSTACK** es un monorepo de ingeniería diseñado para resolver problemas reales de **ingesta de datos, validación de esquemas y procesamiento masivo por lotes (Batch)**. Ambos proyectos comparten una filosofía común: **transparencia operativa**. El usuario no solo ejecuta procesos en segundo plano, sino que dispone de consolas interactivas en Angular para auditar cada fila, diagnosticar errores, comparar rendimiento y gestionar el ciclo de vida completo del dato.

---

## 🚀 Ecosistema de Aplicaciones

| Proyecto | Dominio | Capacidades Clave | Stack Principal | Puerto Web |
| :--- | :--- | :--- | :--- | :---: |
| **[DataClean](DataClean/README.md)** | Calidad y Gobernanza del Dato | Ingesta de ficheros, validación dinámica por esquema, edición in-situ de incidencias y revalidación instantánea. | Angular, Spring Boot, PostgreSQL | `8080` |
| **[NominaRix](NominaRix/README.md)** | Procesamiento Batch y Rendimiento | Ejecución de lotes de nóminas, comparativa **Secuencial vs. Paralelo**, auditoría histórica, exportación de informes y métricas. | Angular, Spring Batch, PostgreSQL, Grafana | `4200` |

---

### 🔍 [DataClean](DataClean/README.md) · Motor de Validación y Saneamiento
> *Convierte ficheros crudos con errores en datasets listos para producción sin abandonar el navegador.*

* **Validación Granular:** Aplica reglas de negocio y tipado estricto detectando incidencias exactas por **fila y campo**.
* **Consola de Remediación:** Visualiza los registros corruptos, edita los valores directamente desde la interfaz web y lanza una nueva pasada de validación.
* **Modo Sandbox Integrado:** Incluye un dataset de muestra listo para ejecutarse con un clic y recorrer todo el flujo *Ingesta $\rightarrow$ Diagnóstico $\rightarrow$ Corrección $\rightarrow$ Exportación*.

---

### ⚙️ [NominaRix](NominaRix/README.md) · Procesamiento Batch de Nóminas
> *Orquestación de tareas pesadas con control total sobre la concurrencia y observabilidad de métricas.*

* **Benchmarking Secuencial vs. Paralelo:** Ejecuta un mismo lote bajo distintos modelos de concurrencia en **Spring Batch** para medir tiempos de respuesta y *throughput*.
* **Trazabilidad e Historial:** Persistencia completa de cada *Job Execution*, permitiendo auditar estados, reprocesar lotes fallidos y descargar los informes resultantes.
* **Observabilidad Lista para Producción:** Integración con **Spring Boot Actuator** y **Grafana** para monitorizar la salud y rendimiento del sistema.

---

## 🏗️ Arquitectura y Flujo de Datos

Ambos sistemas están desacoplados y contenerizados, siguiendo una arquitectura limpia orientada a la resiliencia y facilidad de despliegue:

```mermaid
flowchart LR
    subgraph Client ["Capa de Presentación"]
        UI["Consola Web (Angular)"]
    end

    subgraph Core ["Capa de Procesamiento (Backend)"]
        API["REST API (Spring Boot)"]
        BATCH["Motor Batch & Validación (Spring Batch)"]
    end

    subgraph Data ["Persistencia y Observabilidad"]
        DB[("PostgreSQL")]
        MON["Actuator / Grafana"]
    end

    UI <-->|"JSON / Ficheros (HTTP)"| API
    API <--> BATCH
    BATCH <-->|"Lectura / Escritura / Estado"| DB
    API -.->|"Métricas & Health"| MON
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
<summary><strong>🟦 Opción A: Arrancar DataClean</strong> (<code>http://localhost:8080</code>)</summary>

```bash
cd DataClean
docker compose up --build -d
```

1. Abre tu navegador en **`http://localhost:8080`**.
2. En la consola principal, haz clic en **Ejecutar ejemplo** para cargar el fichero de muestra, inspeccionar las filas válidas, corregir las incidencias detectadas y revalidar.

</details>

<details>
<summary><strong>🟩 Opción B: Arrancar NominaRix</strong> (<code>http://localhost:4200</code>)</summary>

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

<div align="center">
  <sub>Desarrollado por <strong>Fèlix</strong> (<a href="https://github.com/xilefvm">@xilefvm</a>) · Distribuido bajo <a href="LICENSE">Licencia MIT</a></sub>
</div>
