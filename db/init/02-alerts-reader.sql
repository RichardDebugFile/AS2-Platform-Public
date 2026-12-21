-- Usuario de solo lectura con el que alerts-service ejecuta las consultas de las reglas DATA (HU-21).
-- Solo puede leer la base de documentos: aunque una consulta pasara la validacion del texto, la base no
-- le permite modificar nada. Idempotente: se aplica al crear el volumen y, en instalaciones existentes,
-- en cada arranque (start.sh) y despliegue (deploy-version.sh). La contrasena de desarrollo la cambia
-- 10-service-passwords.sh por ALERTS_READER_DB_PASSWORD del .env.
\set ON_ERROR_STOP on

DO $$
BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'alerts_reader') THEN
    CREATE ROLE alerts_reader LOGIN PASSWORD 'alerts_reader' NOSUPERUSER NOCREATEDB NOCREATEROLE;
  END IF;
END
$$;

-- Lo que el rol puede tener por haberse creado en otra base, ademas de la conexion a documents.
REVOKE ALL ON DATABASE auth, partners, alerts FROM alerts_reader;
GRANT CONNECT ON DATABASE documents TO alerts_reader;

\connect documents
GRANT USAGE ON SCHEMA public TO alerts_reader;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO alerts_reader;
-- Las tablas que creen las migraciones futuras de documents-service tambien quedan legibles.
ALTER DEFAULT PRIVILEGES FOR ROLE documents IN SCHEMA public GRANT SELECT ON TABLES TO alerts_reader;
