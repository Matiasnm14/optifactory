# Optifactory

Optifactory es una API Spring Boot con una pantalla React para consultar el estado de las líneas de producción (HU-01). La demo usa PostgreSQL local en Windows o Linux; **no requiere Docker Desktop**. Carga datos de ejemplo para HU-01. No es el simulador ni la recepción automática de mensajes de HU-22.

## 1. Requisitos

- Java 21.
- Node.js 18 o posterior, con npm.
- PostgreSQL 18, incluido el servidor y las herramientas de línea de comandos (`psql` y `pg_isready`), iniciado en `localhost:5432`.
- Windows 10/11 con PowerShell, o Linux con Bash y `sudo` (por ejemplo, Ubuntu o Debian).

**pgAdmin por sí solo no basta.** pgAdmin es solo una herramienta para ver y administrar bases. Cada compañero necesita instalar PostgreSQL Server en su computadora y tener iniciado el servicio local; la aplicación crea y usa una base local independiente en cada equipo. pgAdmin es opcional y no es necesario para arrancar la demo.

En la terminal comprueba que Java y Node están disponibles:

```powershell
java -version
node --version
npm --version
```

En **Windows**, comprueba que PostgreSQL Server esté instalado e iniciado:

```powershell
Get-Service postgresql-x64-18
```

El estado debe ser `Running`. Si el comando dice que no encuentra el servicio, instala PostgreSQL Server; instalar solamente pgAdmin no lo crea. Si aparece `Stopped`, abre **Servicios** desde Inicio, busca `postgresql-x64-18` y pulsa **Iniciar**. En **Linux**, comprueba que `pg_isready -h localhost -p 5432` responda; si no, inicia PostgreSQL con el gestor de servicios de tu distribución. No hace falta abrir pgAdmin para correr la demo.

### Si aún vas a instalar PostgreSQL

En **Windows**, en el instalador de PostgreSQL selecciona **PostgreSQL Server** y **Command Line Tools**. Elige y guarda la contraseña del usuario administrador `postgres`: es la que pedirá el script una sola vez para crear la base local y el usuario de la aplicación. No es la contraseña de pgAdmin. pgAdmin y Stack Builder son opcionales. Deja el puerto predeterminado `5432`.

En **Linux**, instala PostgreSQL Server y el cliente `psql` desde los paquetes de tu distribución, e inicia el servidor en el puerto `5432`. El script usa `sudo -u postgres` la primera vez para crear el usuario y la base; puede pedir la contraseña de tu cuenta de Linux. Tu cuenta debe tener permiso para usar `sudo` y el usuario local `postgres` debe poder conectarse por el socket local.

## 2. Abre el proyecto

Clona el repositorio desde GitHub o descarga tu copia y, en VS Code, abre la carpeta raíz `optifactory`. Selecciona **Terminal → Nueva terminal**. Ejecuta el comando de tu sistema desde esa carpeta. Si acabas de instalar Node.js o Java, cierra y vuelve a abrir VS Code para que recargue el `PATH`.

## 3. Inicia la demo con un comando

En **Windows / PowerShell**, pega:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\scripts\iniciar-demo.ps1"
```

En **Linux / Bash**, pega:

```bash
bash ./scripts/iniciar-demo-linux.sh
```

La primera vez se prepara la base local. Windows te pedirá la contraseña que elegiste para `postgres`; Linux puede solicitar la contraseña de `sudo`. Si la base ya está preparada y el usuario de la aplicación conecta correctamente, no vuelve a pedirla. En los siguientes arranques pega el mismo comando. Las bases anteriores `optifactory_demo` y `optifactory_demo_hu01`, si existen, quedan intactas. La demo actual usa `optifactory_demo_hu01_v13`: aplica V10 de #211 y V13/V14 de HU-01; V11/V12 quedan reservadas para #210 cuando se integre. Esta base nueva evita reutilizar el historial Flyway de las migraciones antiguas de HU-01.

El script instala las dependencias de la vista, la compila, empaqueta el backend y lo inicia. Al iniciar, la aplicación aplica las migraciones y carga los datos de ejemplo de HU-01. Cada compañero ejecuta el comando en su computadora: el código, las migraciones y los datos demo vienen del repo; la base PostgreSQL queda local en cada equipo. No se comparte una base de datos entre compañeros.

El programa usa estas credenciales locales para conectarse a la base. No son la contraseña `postgres` que se pide durante la preparación:

| Campo | Valor |
| --- | --- |
| Host | `localhost` |
| Puerto | `5432` |
| Base | `optifactory_demo_hu01_v13` |
| Usuario | `optifactory_demo` |
| Contraseña | `demo-local-hu01` |

Antes de compilar, el script confirma que PostgreSQL funciona y que el puerto `8080` está libre. Instala las dependencias de React con npm según `package-lock.json`, compila la pantalla, empaqueta el backend y lo inicia conectado a PostgreSQL local. La primera ejecución puede tardar mientras npm y Maven descargan dependencias. Deja abierta esa terminal mientras uses la aplicación. El perfil demo escucha solo en `127.0.0.1` en ambos sistemas.

Cuando aparezca `Started OptifacotryApplication`, abre [http://localhost:8080/monitoreo/](http://localhost:8080/monitoreo/). Si ves una pantalla de inicio de sesión, usa estas credenciales de la aplicación (no las de PostgreSQL):

- Usuario de demo: `sebas-sst`
- Contraseña de demo: `demo-hu01-local`

Estas credenciales son iguales para quienes ejecuten el perfil local de demo, porque la aplicación las define para desarrollo. No contienen ni comparten la contraseña personal de `postgres`. El perfil demo escucha solo en `127.0.0.1` y no debe usarse en producción.

## 4. Comprueba HU-01 (opcional)

1. Inicia sesión y revisa nombre de línea, estado, órdenes activas, fecha de actualización, fuente y vigencia.
2. Filtra por área; prueba ordenar y pasar de página. Un área autorizada sin líneas debe mostrar una lista vacía.
3. Abre el detalle de una línea y registra una observación (`OPERANDO`, `DISPONIBLE` o `DETENIDA`).
4. Recarga el detalle: debe aparecer el nuevo responsable y la fecha; el registro anterior debe seguir en el historial de PostgreSQL.
5. Revisa una línea sin datos, una inactiva y una observación antigua. La antigua conserva su estado como último estado conocido; la pérdida de comunicación no debe inventar una parada.
6. Cierra sesión y confirma que `/monitoreo/` pide autenticación de nuevo.

El contrato de aceptación, API, reglas y cobertura de subtareas está en [docs/p5/HU01_ESTADO_LINEAS.md](docs/p5/HU01_ESTADO_LINEAS.md).

## 5. Inspecciona los datos en pgAdmin (opcional)

Abre pgAdmin y selecciona **Add New Server**:

1. En **General → Name**, escribe `Optifactory local`.
2. En **Connection**, configura Host `localhost`, Port `5432`, Maintenance database `optifactory_demo_hu01_v13`, Username `optifactory_demo` y Password `demo-local-hu01`.
3. Pulsa **Save**. En el árbol, expande **Servers → Optifactory local → Databases → optifactory_demo_hu01_v13 → Schemas → public → Tables**.

Las tablas clave incluyen `lineas`, `areas`, `historial_estados_operativos`, `ordenes_produccion`, `fuentes_integracion`, `mensajes_recibidos`, `usuarios` y `usuario_roles`. Para ver los registros, abre **Tools → Query Tool** y ejecuta, por ejemplo:

```sql
SELECT l.nombre, h.estado, h.tipo_fuente, h.origen_en, h.recibido_en
FROM lineas l
LEFT JOIN LATERAL (
  SELECT estado, tipo_fuente, origen_en, recibido_en
  FROM historial_estados_operativos
  WHERE linea_id = l.id
  ORDER BY COALESCE(origen_en, recibido_en) DESC, recibido_en DESC, id DESC
  LIMIT 1
) h ON true
ORDER BY l.nombre;
```

## 6. Detén la demo

En la terminal donde ejecutaste el script de inicio de tu sistema, pulsa `Ctrl+C`. PostgreSQL y los datos quedan en el equipo; no se eliminan al cerrar la aplicación.

## Solución rápida de problemas

- **`node` o `npm` no se reconoce:** cierra y vuelve a abrir VS Code para recargar el `PATH`; comprueba `node --version` y `npm --version`.
- **No se encuentra `psql.exe`:** vuelve a ejecutar el instalador de PostgreSQL y confirma que esté seleccionado **Command Line Tools**.
- **No se puede conectar como `postgres`:** el script solicita la contraseña creada durante la instalación. No es la contraseña de pgAdmin ni la del usuario `optifactory_demo`.
- **El puerto 5432 está ocupado o el servicio no inicia:** revisa el servicio `postgresql-x64-18` en Servicios de Windows antes de arrancar la demo.
- **No se puede conectar a `optifactory_demo_hu01_v13`:** confirma que el servidor esté `Running` y vuelve a ejecutar el comando único. Si solicita la contraseña, escribe la de `postgres`.
- **El puerto 8080 está ocupado:** cierra la instancia anterior de Optifactory con `Ctrl+C` en su terminal.
- **Falla Maven por descarga o red:** vuelve a ejecutar el comando de inicio cuando haya conexión a Internet; no reinstales PostgreSQL.
- **pgAdmin no abre:** es independiente del servidor y de la aplicación; la demo puede ejecutarse sin pgAdmin.
- **Linux: `sudo -u postgres` falla:** revisa que PostgreSQL Server haya creado el usuario del sistema `postgres` y que tu cuenta tenga permiso para usar `sudo`. Si tu instalación usa otra forma de administrar PostgreSQL, prepara manualmente el rol y la base indicados arriba.

## Pruebas automatizadas

La verificación Maven habitual (./mvnw verify en Linux o .\mvnw.cmd verify en Windows) usa PostgreSQL 18 en contenedores desechables. Requiere Docker y no modifica bases locales. Maven también compila la vista React al empaquetar el JAR.

### PostgreSQL local (opcional)

Las pruebas no son necesarias para usar la demo. En Windows, si quieres ejecutarlas, primero prepara también las bases locales de prueba con este comando y la contraseña de `postgres`:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\scripts\preparar-postgres-local.ps1"
```

Después ejecuta la verificación. Usa bases separadas de `optifactory_demo_hu01_v13`; **borra y recrea sus esquemas**. No guardes ahí datos que quieras conservar.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\scripts\verificar.ps1"
```

En **Linux**, después de preparar la demo una vez, usa este comando. Crea las bases de prueba si no existen; puede pedir la contraseña de `sudo` para hacerlo. También borra y recrea únicamente los esquemas de esas bases de prueba:

```bash
bash ./scripts/verificar-linux.sh
```

La pantalla React se sirve desde la misma aplicación Java con sesión y protección CSRF; no requiere otro servidor web ni configurar CORS. El perfil `demo` no se activa por defecto.

La guía de contrato, estados, API, seguridad y trazabilidad de las subtareas está en [HU01_ESTADO_LINEAS.md](docs/p5/HU01_ESTADO_LINEAS.md). Ninguno de los scripts crea commits ni publica cambios en GitHub.
