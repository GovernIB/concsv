-- ConCSV 2.2.2: límits de mida de la memòria cau de documents (editables des del backoffice).
-- S'inicialitzen amb el valor per defecte del codi (1024 MB en total i 50 MB per document), perquè es vegin al backoffice.
-- Un valor 0 vol dir sense límit.
-- Requereix les taules de propietats (concsv_2.2.1_05_propietats.sql).

INSERT INTO CSV_CONFIG (KEY, VALUE, DESCRIPTION, GROUP_CODE, TYPE_CODE, POSITION, JBOSS_PROPERTY) VALUES ('es.caib.concsv.cache.mida.maxima.mb', '1024', 'Mida màxima total de la memòria cau en MB; en superar-la s''esborren els documents més antics (per defecte, 1024; 0 = sense límit)', 'CACHE', 'INT', 2, 0);
INSERT INTO CSV_CONFIG (KEY, VALUE, DESCRIPTION, GROUP_CODE, TYPE_CODE, POSITION, JBOSS_PROPERTY) VALUES ('es.caib.concsv.cache.mida.document.maxima.mb', '50', 'Mida màxima d''un document a la memòria cau en MB; si és més gran no es desa (per defecte, 50; 0 = sense límit)', 'CACHE', 'INT', 3, 0);

COMMIT;
