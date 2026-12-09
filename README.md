# 🚀 FULLSTACK

### Portfolio de proyectos full stack

Soluciones reales que combinan front-end y back-end. Cada proyecto vive en su propia carpeta, con su código, dependencias y documentación independientes.

**`Licencia MIT`**

---

## 📌 Índice

- [Proyectos](#-proyectos)
- [Estructura del repositorio](#-estructura-del-repositorio)
- [Inicio rápido](#-inicio-rápido)
- [Convenciones](#-convenciones)
- [Contribuir](#-contribuir)
- [Licencia](#-licencia)

---

## 🧭 Proyectos

| Proyecto | Descripción | Stack | Estado |
|----------|-------------|-------|--------|
| 🧹 [DataClean](./DataClean) | Limpieza y tratamiento de datos | — | ✅ Estable |
| 💶 [NominaRix](./NominaRix) | Procesamiento batch de nóminas con auditoría, reproceso y consola de operaciones | Java 21 · Spring Boot 3.4 · Spring Batch · PostgreSQL · Angular 19 · Docker | ✅ Estable |

> Cada proyecto nuevo añade una fila a esta tabla con su nombre, una línea de descripción, su stack y su estado (🚧 en desarrollo, ✅ estable, 🗄️ archivado). Los detalles técnicos de cada proyecto viven en su propio README.

### 💶 NominaRix, en resumen

- **Batch de nóminas** con Spring Batch: lectura de CSV, validación, cálculo, escritura idempotente y reintentos.
- **Consola Angular** para subir ficheros, lanzar ejecuciones (`SEQUENTIAL` / `PARALLEL`), seguir KPIs y revisar el historial.
- **Base de datos versionada** con Flyway y **observabilidad** con Prometheus y Grafana.
- **Calidad:** tests de backend y frontend, cobertura al 100 % y análisis continuo con SonarQube.

Más detalles, arranque con Docker y configuración en [NominaRix/README.md](./NominaRix/README.md).

---

## 🗂️ Estructura del repositorio

```text
FULLSTACK/
├── DataClean/          # 🧹 Limpieza de datos
│   └── README.md       # Documentación propia del proyecto
├── NominaRix/          # 💶 Procesamiento batch de nóminas (Java + Angular)
│   └── README.md       # Documentación propia del proyecto
├── README.md           # Este archivo
└── LICENSE             # MIT
```

---

## ⚡ Inicio rápido

```bash
# 1. Clonar el repositorio
git clone https://github.com/xilefvm/FULLSTACK.git
cd FULLSTACK

# 2. Entrar en el proyecto que quieras ejecutar
cd NominaRix      # o cd DataClean
```

Cada proyecto indica en su README los requisitos, la configuración y los pasos de ejecución. En NominaRix, las credenciales de base de datos y Grafana se definen en un `.env` local a partir de `.env.example`; nunca se versionan.

---

## 📐 Convenciones

- **Commits**: [Conventional Commits](https://www.conventionalcommits.org/es/v1.0.0/), por ejemplo `feat: añade validación de entrada`.
- **Ramas**: `feature/<descripción>`, `fix/<descripción>`, `docs/<descripción>`.
- **Código**: nombres en inglés, comentarios en español cuando aporten contexto.
- **Versiones**: [SemVer](https://semver.org/lang/es/) por proyecto.
- **Secretos**: nunca se suben tokens ni contraseñas. Se pasan por variables de entorno o por un `.env` ignorado por git.

---

## 🤝 Contribuir

1. 🍴 Haz un fork del repositorio.
2. 🌿 Crea una rama desde `main`: `git checkout -b feature/mi-cambio`.
3. ✅ Comprueba que el proyecto afectado sigue funcionando (tests y build).
4. 💾 Haz commit siguiendo las convenciones.
5. 🚀 Abre un Pull Request con una descripción clara del cambio y cómo probarlo.

---

## 📄 Licencia

Distribuido bajo la **Licencia MIT**. Consulta el archivo [LICENSE](./LICENSE) para más detalles.

---

<sub>Mantenido por **Fèlix**.</sub>
