-- ConCSV 2.2.1: nou estat WARNING al monitor d'integracions (document no trobat).
-- La columna ESTAT ja admet el valor (VARCHAR2(16 CHAR), sense restricció CHECK): només s'actualitza el comentari.
-- Requereix la taula del monitor (concsv_2.2.1_07_integracio_accio.sql).

COMMENT ON COLUMN CSV_INTEGRACIO_ACCIO.ESTAT IS 'OK, WARNING (document no trobat) o ERROR';
