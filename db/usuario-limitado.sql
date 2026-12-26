-- Usuario de base de datos que solo puede leer y escribir filas (no cambiar tablas).
-- Ejecutar UNA vez como administrador, sobre la base de la aplicación y con las tablas ya creadas:
--   psql "URL_DE_ADMIN" -v clave="una-contraseña-larga-y-nueva" -f db/usuario-limitado.sql
-- Después, en las variables de la aplicación: PGUSER=nichehunter_app, PGPASSWORD=la de arriba, DDL_AUTO=validate.
-- Para volver atrás: restaurar PGUSER y PGPASSWORD anteriores y quitar DDL_AUTO.
-- Ojo: un cambio futuro en las tablas habrá que aplicarlo con el usuario administrador.

CREATE ROLE nichehunter_app LOGIN PASSWORD :'clave';
GRANT USAGE ON SCHEMA public TO nichehunter_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO nichehunter_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO nichehunter_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO nichehunter_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO nichehunter_app;
