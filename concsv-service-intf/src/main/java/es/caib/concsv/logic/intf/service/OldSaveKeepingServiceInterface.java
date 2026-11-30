package es.caib.concsv.logic.intf.service;

import es.caib.concsv.logic.intf.exception.DuplicatedHashException;
import es.caib.concsv.logic.intf.exception.GenericServiceException;
import es.caib.concsv.logic.intf.model.DocumentContent;
import es.caib.concsv.logic.intf.model.DocumentInfo;

public interface OldSaveKeepingServiceInterface {

    /** Consulta el document i en valida les firmes a @firma: com {@code checkHash(hash, true)}. */
    DocumentInfo checkHash(String hash) throws GenericServiceException, DuplicatedHashException;

    /**
     * Consulta el document a la custòdia antiga.
     * @param validarFirmes si és {@code false} (descàrrega de l'original, #25) no se'n descarrega el PDF ni
     *        se'n validen les firmes a @firma: els signants són els del XML de custòdia i la informació
     *        retornada té {@code senseValidacioFirmes} a {@code true}.
     */
    DocumentInfo checkHash(String hash, boolean validarFirmes) throws GenericServiceException, DuplicatedHashException;

    DocumentContent getDocument(String hash) throws GenericServiceException;
}
