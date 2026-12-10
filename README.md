<h1 align="center">FULLSTACK</h1>
<p align="center"><strong>Aplicaciones web para operar y supervisar procesos de datos</strong></p>
<p align="center">De la carga de un fichero al resultado, con una consola para seguir cada ejecución.</p>

---

## Proyectos

<table>
  <thead>
    <tr>
      <th align="left" width="50%"><a href="DataClean/README.md">DataClean</a></th>
      <th align="left" width="50%"><a href="NominaRix/README.md">NominaRix</a></th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td><strong>Calidad y validación de datos</strong><br>Aplica reglas a los ficheros, localiza las filas con incidencias y corrige los datos antes de validarlos de nuevo.</td>
      <td><strong>Procesamiento de nóminas</strong><br>Ejecuta lotes secuenciales o paralelos, consulta el historial y descarga informes de los resultados.</td>
    </tr>
    <tr>
      <td><code>Validación asíncrona</code> · <code>Esquemas versionados</code></td>
      <td><code>Reproceso</code> · <code>Auditoría</code> · <code>Observabilidad</code></td>
    </tr>
  </tbody>
</table>

## Stack compartido

| Consola web | API y procesos | Almacenamiento | Entorno local |
| :--- | :--- | :--- | :--- |
| **Angular** · interfaz de operación | **Java · Spring Boot · Spring Batch** · API y trabajo por lotes | **PostgreSQL** · datos de la aplicación | **Docker Compose** · servicios del proyecto |

Cada aplicación mantiene sus propias versiones y dependencias.

## Ejecutar en local

Con **Docker y Compose v2** en marcha, clona la colección y elige una de las dos carpetas.

```bash
git clone https://github.com/xilefvm/FULLSTACK.git
cd FULLSTACK
```

| Proyecto | Preparación en su carpeta | Consola por defecto |
| :--- | :--- | :--- |
| **DataClean** | Ejecuta `docker compose up --build -d`. En la consola, pulsa **Ejecutar ejemplo** para ver una validación. | `http://localhost:8080` |
| **NominaRix** | Copia `.env.example` a `.env`, define `POSTGRES_PASSWORD` y `GRAFANA_PASSWORD` para el entorno local y ejecuta `docker compose up -d --build`. | `http://localhost:4200` |

> [!NOTE]
> DataClean y la API de NominaRix usan el puerto `8080` por defecto. Si los levantas a la vez, cambia el puerto de DataClean mediante `DATACLEAN_PORT` o el de NominaRix mediante `BACKEND_PORT` en el `.env` del proyecto correspondiente.

<details>
<summary><strong>Desarrollo y contribución</strong></summary>

El código Java y la consola Angular viven en la carpeta de cada aplicación. Consulta su README para preparar el JDK y Node.js, ejecutar las pruebas y compilar los servicios que hayas modificado.

Antes de abrir un pull request, verifica el proyecto afectado y describe cómo reproducir el cambio. Mantén las contraseñas y los tokens en la configuración local.

</details>

---

<p align="center"><sub>Mantenido por Fèlix · <a href="LICENSE">Licencia MIT</a></sub></p>
