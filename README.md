# ![FULLSTACK · Procesamiento de datos y consolas de operación. Flujo de entrada, proceso y resultado.](docs/fullstack-portada.png)

## Elige qué quieres probar

### [DataClean](DataClean/README.md) · Validación de datos

Carga un fichero, aplica un esquema y localiza las incidencias por fila y campo. Corrige los valores en el panel y vuelve a validar. La consola incluye un ejemplo para recorrer el flujo completo.

### [NominaRix](NominaRix/README.md) · Procesamiento de nóminas

Ejecuta un lote de nóminas, compara los modos secuencial y paralelo y revisa el resultado en el historial. La consola permite reprocesar lotes y descargar los informes generados.

---

## Qué hay detrás del panel

**Angular** presenta los datos y el estado de cada ejecución. **Java, Spring Boot y Spring Batch** exponen la API y procesan los ficheros. **PostgreSQL** conserva los resultados y **Docker Compose** reúne los servicios de cada proyecto para ejecutarlos en local.

## Arranque local

Con Docker y Compose v2 en marcha, clona la colección y entra en el proyecto elegido.

```bash
git clone https://github.com/xilefvm/FULLSTACK.git
cd FULLSTACK
```

<details>
<summary><strong>Arrancar DataClean</strong> · <code>localhost:8080</code></summary>

```bash
cd DataClean
docker compose up --build -d
```

En la consola, pulsa **Ejecutar ejemplo** para inspeccionar las filas válidas y las incidencias del fichero de muestra.

</details>

<details>
<summary><strong>Arrancar NominaRix</strong> · <code>localhost:4200</code></summary>

Entra en `NominaRix`, copia `.env.example` a `.env` y define `POSTGRES_PASSWORD` y `GRAFANA_PASSWORD` para el entorno local.

```bash
docker compose up -d --build
```

Cuando la API responda en `http://localhost:8080/actuator/health`, abre la consola y lanza un lote con datos de prueba.

</details>

> [!NOTE]
> Si ejecutas ambos proyectos a la vez, cambia el puerto de DataClean mediante `DATACLEAN_PORT` o el de la API de NominaRix mediante `BACKEND_PORT` en el `.env` correspondiente. Ambos usan `8080` de forma predeterminada.

---

<p align="center"><sub>Fèlix · <a href="LICENSE">Licencia MIT</a></sub></p>
