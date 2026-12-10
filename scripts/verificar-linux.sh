#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

for command in java psql pg_isready; do
  command -v "$command" >/dev/null 2>&1 || { echo "Falta $command en el PATH." >&2; exit 1; }
done
if ! pg_isready -q -h localhost -p 5432; then
  echo 'PostgreSQL no responde en localhost:5432.' >&2
  exit 1
fi

export PGPASSWORD='demo-local-hu01'
if ! psql -X -At -v ON_ERROR_STOP=1 -h localhost -p 5432 -U optifactory_demo -d postgres -c 'SELECT 1' >/dev/null 2>&1; then
  echo 'Ejecuta primero bash ./scripts/iniciar-demo-linux.sh para preparar el usuario local.' >&2
  exit 1
fi

for database in optifactory_test_api optifactory_test_hu01; do
  owner="$(psql -X -At -v ON_ERROR_STOP=1 -h localhost -p 5432 -U optifactory_demo -d postgres -c "SELECT pg_get_userbyid(datdba) FROM pg_database WHERE datname = '$database'")"
  if [[ -z "$owner" ]]; then
    command -v sudo >/dev/null 2>&1 || { echo "Se necesita sudo para crear $database." >&2; exit 1; }
    sudo -u postgres psql -X -v ON_ERROR_STOP=1 -d postgres -c "CREATE DATABASE $database OWNER optifactory_demo"
  elif [[ "$owner" != optifactory_demo ]]; then
    echo "$database pertenece a $owner; no se modificó." >&2
    exit 1
  fi
done

# Estas bases son exclusivamente de prueba: se recrean sus esquemas.
psql -X -v ON_ERROR_STOP=1 -h localhost -p 5432 -U optifactory_demo -d optifactory_test_api -c 'DROP SCHEMA IF EXISTS roles_legacy_test CASCADE'
for database in optifactory_test_api optifactory_test_hu01; do
  psql -X -v ON_ERROR_STOP=1 -h localhost -p 5432 -U optifactory_demo -d "$database" -c 'DROP SCHEMA IF EXISTS public CASCADE'
  psql -X -v ON_ERROR_STOP=1 -h localhost -p 5432 -U optifactory_demo -d "$database" -c 'CREATE SCHEMA public AUTHORIZATION optifactory_demo'
done
export OPTIFACTORY_API_TEST_DB_URL='jdbc:postgresql://localhost:5432/optifactory_test_api'
export OPTIFACTORY_HU01_TEST_DB_URL='jdbc:postgresql://localhost:5432/optifactory_test_hu01'
export OPTIFACTORY_HU22_TEST_DB_URL="$OPTIFACTORY_HU01_TEST_DB_URL"
export OPTIFACTORY_HU23_TEST_DB_URL="$OPTIFACTORY_HU01_TEST_DB_URL"
export OPTIFACTORY_TEST_DB_URL="$OPTIFACTORY_API_TEST_DB_URL"
export OPTIFACTORY_TEST_DB_USERNAME='optifactory_demo'
export OPTIFACTORY_TEST_DB_PASSWORD="$PGPASSWORD"
bash ./mvnw -B -ntp '-Dspring-boot.repackage.skip=true' verify
