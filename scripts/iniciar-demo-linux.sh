#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

for command in java node npm psql pg_isready; do
  command -v "$command" >/dev/null 2>&1 || { echo "Falta $command en el PATH." >&2; exit 1; }
done
if ! pg_isready -q -h localhost -p 5432; then
  echo 'PostgreSQL no responde en localhost:5432. Inicia su servicio y vuelve a intentarlo.' >&2
  exit 1
fi

export PGPASSWORD="${OPTIFACTORY_DEMO_DB_PASSWORD:-demo-local-hu01}"
if ! psql -X -At -v ON_ERROR_STOP=1 -h localhost -p 5432 -U optifactory_demo -d optifactory_demo_hu01_v13 -c 'SELECT 1' >/dev/null 2>&1; then
  command -v sudo >/dev/null 2>&1 || { echo 'Se necesita sudo para preparar PostgreSQL por primera vez.' >&2; exit 1; }
  if [[ "$PGPASSWORD" != 'demo-local-hu01' ]]; then
    echo 'La preparación inicial usa la contraseña demo-local-hu01. Quita OPTIFACTORY_DEMO_DB_PASSWORD y vuelve a ejecutar el script.' >&2
    exit 1
  fi
  echo 'Preparando la base local. sudo puede pedir tu contraseña de Linux.'
  sudo -u postgres psql -X -v ON_ERROR_STOP=1 -d postgres <<'SQL'
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'optifactory_demo') THEN
    CREATE ROLE optifactory_demo LOGIN PASSWORD 'demo-local-hu01';
  ELSE
    ALTER ROLE optifactory_demo WITH LOGIN PASSWORD 'demo-local-hu01';
  END IF;
END
$$;
SQL
  owner="$(sudo -u postgres psql -X -At -v ON_ERROR_STOP=1 -d postgres -c "SELECT pg_get_userbyid(datdba) FROM pg_database WHERE datname = 'optifactory_demo_hu01_v13'")"
  if [[ -z "$owner" ]]; then
    sudo -u postgres psql -X -v ON_ERROR_STOP=1 -d postgres -c 'CREATE DATABASE optifactory_demo_hu01_v13 OWNER optifactory_demo'
  elif [[ "$owner" != optifactory_demo ]]; then
    echo "La base optifactory_demo_hu01_v13 ya pertenece a $owner; no se modificó." >&2
    exit 1
  fi
  psql -X -At -v ON_ERROR_STOP=1 -h localhost -p 5432 -U optifactory_demo -d optifactory_demo_hu01_v13 -c 'SELECT 1' >/dev/null
fi

if (echo >/dev/tcp/127.0.0.1/8080) >/dev/null 2>&1; then
  echo 'El puerto 8080 está ocupado. Detén la otra aplicación antes de continuar.' >&2
  exit 1
fi

cd frontend
if ! npm ls --depth=0 --offline >/dev/null 2>&1; then
  npm ci --ignore-scripts
fi
node build.mjs
cd ..

# Evita que un build anterior deje dos migraciones con el mismo número.
rm -f -- data/target/classes/db/migration/V6__consulta_estados_lineas.sql \
  data/target/classes/db/migration/V7__contrato_estados_lineas.sql
bash ./mvnw -B -ntp package -DskipTests
echo 'Abre http://localhost:8080/monitoreo/ (usuario: sebas-sst; contraseña: demo-hu01-local)'
java -jar optifacotry-api/target/optifacotry-api-0.0.1-SNAPSHOT.jar --spring.profiles.active=demo
