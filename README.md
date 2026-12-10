# FULLSTACK

## Proyectos

| Proyecto | Qué puedes hacer |
| :--- | :--- |
| **[DataClean](DataClean/README.md)** | Define reglas para tus ficheros y localiza las incidencias por fila y campo. |
| **[NominaRix](NominaRix/README.md)** | Compara ejecuciones secuenciales y paralelas de un lote de nóminas y descarga sus informes. |

```mermaid
flowchart TB
    subgraph D["DataClean"]
        direction LR
        A["Importar ficheros"] --> B["Validar el esquema"] --> C["Corregir incidencias"]
        C -.->|Revalidar| B
    end
    subgraph N["NominaRix"]
        direction LR
        E["Cargar un lote"] --> F["Calcular nóminas"] --> G["Consultar resultados"]
        G -.->|Reprocesar| F
    end
    classDef quality fill:#10332F,stroke:#7AF1C6,color:#F1F6FC;
    classDef payroll fill:#272F53,stroke:#C8B9FF,color:#F1F6FC;
    class A,B,C quality;
    class E,F,G payroll;
```

## Stack compartido

| Interfaz | API y procesos | Persistencia | Entorno local |
| :--- | :--- | :--- | :--- |
| Angular | Java · Spring Boot · Spring Batch | PostgreSQL | Docker Compose |

## Ejecutar en local

Con Docker y Compose v2 en marcha, clona la colección y despliega el proyecto que quieras probar.

```bash
git clone https://github.com/xilefvm/FULLSTACK.git
cd FULLSTACK
```

<details>
<summary><strong>DataClean</strong> · <code>localhost:8080</code></summary>

```bash
cd DataClean
docker compose up --build -d
```

Abre el panel y pulsa **Ejecutar ejemplo** para inspeccionar las incidencias del fichero de muestra.

</details>

<details>
<summary><strong>NominaRix</strong> · <code>localhost:4200</code></summary>

Entra en `NominaRix`, copia `.env.example` a `.env` y define `POSTGRES_PASSWORD` y `GRAFANA_PASSWORD` para el entorno local.

```bash
docker compose up -d --build
```

Cuando `http://localhost:8080/actuator/health` devuelva `UP`, abre la consola y lanza un lote con datos de prueba.

</details>

> [!NOTE]
> Si ejecutas ambos proyectos a la vez, cambia el puerto de DataClean con `DATACLEAN_PORT` o el de la API de NominaRix con `BACKEND_PORT` en el `.env` correspondiente. Ambos usan `8080` de forma predeterminada.

---

<p align="center"><sub>Fèlix · <a href="LICENSE">Licencia MIT</a></sub></p>
