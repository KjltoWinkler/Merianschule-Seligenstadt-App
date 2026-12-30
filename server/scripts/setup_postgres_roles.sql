-- Einmaliges Setup auf Managed PostgreSQL (ausführen mit Admin-/Provider-Rolle).
-- Trennt die Migrations-Rolle (Schema-Owner) von der Laufzeit-Rolle (NOBYPASSRLS).
-- Passwörter ausschließlich über Umgebungsvariablen/Secret Manager vergeben!

CREATE ROLE msapp_migrator LOGIN PASSWORD '<STRONG_MIGRATOR_PASSWORD>';
CREATE ROLE msapp_app NOINHERIT LOGIN PASSWORD '<STRONG_APP_PASSWORD>' NOBYPASSRLS;

GRANT USAGE, CREATE ON SCHEMA public TO msapp_migrator;
GRANT USAGE ON SCHEMA public TO msapp_app;

-- Nach dem ersten Flyway-Lauf (als msapp_migrator):
ALTER DEFAULT PRIVILEGES FOR ROLE msapp_migrator IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO msapp_app;

GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO msapp_app;
