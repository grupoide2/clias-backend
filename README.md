# clias-backend

API REST del sistema **CLIAS** (telemedicina — automuestreo de VPH, Universidad de Cuenca).
Da servicio a `clias-app` (paciente), `clias-admin` (panel web) y, opcionalmente, `clias-web`.

## Stack

| | |
|---|---|
| Lenguaje | Kotlin (Java 21) |
| Framework | Spring Boot 3.4.2 |
| Persistencia | Spring Data JPA + Hibernate · PostgreSQL 17 · `ddl-auto=update` |
| Seguridad | Spring Security + JWT (roles `ADMIN` / `USER`) |
| Push | Firebase Admin SDK (FCM) |
| Interoperabilidad | HAPI FHIR R4 (endpoints de solo lectura) |
| Build | Maven Wrapper (`mvnw`) |
| Puerto | `9001` |

## Requisitos

- JDK 21
- PostgreSQL 17 accesible (por defecto `localhost:5433`)
- Credenciales de Firebase (service account JSON) para el envío de notificaciones

## Configuración

El archivo real `src/main/resources/application.properties` **no está versionado**.
Crea el tuyo a partir de la plantilla:

```bash
cp src/main/resources/application.properties.example src/main/resources/application.properties
# edita la URL/usuario/contraseña de la base de datos
```

Coloca el JSON del *service account* de Firebase en `src/main/resources/`
(lo carga `configuration/FirebaseConfig.kt`); tampoco se versiona.

## Ejecutar

```bash
./mvnw spring-boot:run          # arranca en http://localhost:9001
./mvnw -q compile               # solo compilar
./mvnw -q test                  # tests (incl. carga de contexto)
```

Docker:

```bash
docker compose up -d            # backend + PostgreSQL
```

## Estructura

```
src/main/kotlin/com/crisordonez/registro/
  controller/     Endpoints REST (+ FHIR)
  service/        Lógica de negocio (interfaz + implementación por dominio)
  repository/     Spring Data repositories
  model/
    entities/     @Entity (JPA)
    requests/     DTOs de entrada
    responses/    DTOs de salida
    mapper/       entity ↔ DTO
    enums/
  configuration/  Seguridad, JWT, CORS, Firebase, seeders de catálogos
src/main/resources/
  application.properties.example
  static/         (clias-admin compilado, si se sirve embebido)
storage/recursos/ Binarios subidos por el admin (NO versionado)
```

## Migración a producción

`ddl-auto=update` crea tablas y columnas nuevas al desplegar, pero **no** hace
backfills, borrado de constraints ni columnas generadas. El script consolidado e
idempotente está en **clias-docs** → `dev/backend/migracion-metricas.md` (§ 0).

## Chatbot RAG

El backend hace de puente entre la app y el chatbot RAG, que es el workflow `CLIAS | C Chat API` de
n8n (repo `clias-rag`). La app no llama a n8n directamente: la clave del chatbot queda en el servidor
y se reutiliza el login JWT de la paciente.

```
POST /sesion-chat/chatbot/{sessionPublicId}/mensaje        (rol USER, Bearer JWT)
{ "mensaje": "¿Duele hacerse el automuestreo?" }
→ 200 { "respuesta", "detalle", "recurso", "ruta", "fuentes": [{ "tipo", "etiqueta", "url" }], "interaccionId" }
```

- `sessionPublicId` es el que devuelve `POST /sesion-chat/chatbot/inicio`. La sesión debe ser de tipo
  `CHATBOT` y pertenecer a la usuaria autenticada; si no, responde 404.
- `ruta`:
  - `faq`: respuesta validada por expertas.
  - `rag`: generada con fuentes.
  - `fijo`: guardarraíl de crisis o violencia.
  - `error`: falla interna del chatbot, con mensaje seguro.
- `detalle` es el texto del botón "Más información". `recurso` es un archivo para `/archivo/nombre/{nombre}`.
- Errores:
  - `400`: mensaje vacío o de más de 1000 caracteres.
  - `404`: sesión inexistente o ajena.
  - `503`: chatbot caído, timeout o sin configurar. La respuesta trae un mensaje seguro que la app puede mostrar.
- Privacidad: a n8n solo viajan el `publicId` de la sesión (UUID aleatorio) y el texto. Nunca el teléfono,
  la cédula, el nombre, el `publicId` de la cuenta ni el JWT. El texto de los mensajes no se escribe en los logs.

Configuración (`application.properties`, por variables de entorno):

| Variable | Por defecto | Uso |
| --- | --- | --- |
| `CHATBOT_URL` | `http://localhost:5678/webhook/clias/chat` | Webhook del workflow C |
| `CHATBOT_API_KEY` | (vacía → 503) | Valor de la credencial "CLIAS Chat API key" de n8n |
| `CHATBOT_CONNECT_TIMEOUT` | `5s` | |
| `CHATBOT_READ_TIMEOUT` | `90s` | En local, con el LLM en CPU, usar `300s` |

El cliente usa HTTP/1.1 a propósito. El `HttpClient` del JDK intenta HTTP/2 (`Upgrade: h2c`) sobre
`http://` y el webhook de n8n nunca responde.

Las variables se pueden dejar en un archivo `.env` en la raíz del proyecto (no va a git ni a la imagen).
`application.properties` lo importa con `spring.config.import=optional:file:.env[.properties]` al correr
con el IDE o `mvnw`, y `docker compose` lo lee en el servidor.

Prueba local (backend en el equipo, chatbot en el n8n del servidor GPU):
1. Levantar una base propia para el backend. **No** usar `localhost:5433`, que es el Postgres del RAG:

   ```bash
   docker run -d --name clias-backend-db -e POSTGRES_PASSWORD=postgres \
     -p 127.0.0.1:5434:5432 -v clias-backend-dbdata:/var/lib/postgresql/data postgres:17
   ```

2. Crear `.env` en la raíz:

   ```
   CHATBOT_URL=https://telemedicina.ucuenca.edu.ec/cediaia/n8n/webhook/clias/chat
   CHATBOT_API_KEY=<valor de la credencial "CLIAS Chat API key">
   SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5434/postgres
   ```

3. Arrancar el backend (`./mvnw spring-boot:run` o desde el IDE) y probar con una cuenta de paciente:
   `POST /usuarios/autenticar` → `POST /sesion-chat/chatbot/inicio` → `POST /sesion-chat/chatbot/{id}/mensaje`.

Pruebas unitarias del puente (no necesitan base de datos):
`./mvnw test -Dtest=ChatbotServiceTest -Dsurefire.failIfNoSpecifiedTests=false`.

## Base de conocimiento del chatbot (panel del admin)

El equipo de salud sube desde `clias-admin` guías **ya validadas** (PDF con texto) y las activa o
desactiva. Solo rol `ADMIN`. El backend valida, reenvía a n8n con la `X-API-Key` y registra cada acción
en `auditoria_base_conocimiento` (quién, qué, cuándo).

| Endpoint | Qué hace | n8n |
| --- | --- | --- |
| `GET /admin/base-conocimiento/documentos` | Lista con estado (`procesando`, `listo`, `error`), fragmentos y quién lo subió | F · `GET /clias/documentos` |
| `POST /admin/base-conocimiento/documentos` (multipart) | `archivo` (PDF ≤ 30 MB), `titulo`, `fuente`, `anio`, `tipo`, `nivelAutoridad` (1–4), `url`, `confirmaValidacion=true`. Responde 202 | E · `POST /clias/documentos` |
| `POST /admin/base-conocimiento/documentos/activo` | `{archivo, activo}`: desactivado, el chat no lo usa (se conserva) | F · `POST /clias/documentos/activo` |
| `GET /admin/base-conocimiento/historial` | Últimas 100 acciones del panel | — |

El nombre del archivo se normaliza (sin tildes ni espacios). Respuestas: 400 si faltan datos o no es un
PDF, 409 si el mismo contenido ya está cargado con otro nombre, 400 si n8n no puede extraer texto (PDF
escaneado) y 503 si n8n no responde. La URL de n8n se deriva de `CHATBOT_URL`; para otra, usar
`CHATBOT_DOCUMENTOS_URL`. Requiere la migración `0012` de clias-rag y los workflows E y F publicados.

## Relación con el resto de CLIAS

```
clias-app      consume esta API (JWT de paciente)
clias-admin    consume esta API (JWT de admin)
clias-chatbot  el backend registra sus métricas de uso
clias-rag      chatbot RAG en n8n; el backend le reenvía los mensajes (POST /sesion-chat/chatbot/{id}/mensaje)
clias-docs     documenta endpoints, modelo de datos y migraciones
```
