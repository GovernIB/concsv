package es.caib.concsv.logic.intf.service;

import es.caib.concsv.logic.intf.exception.DocumentNotExistException;
import es.caib.concsv.logic.intf.exception.DuplicatedHashException;
import es.caib.concsv.logic.intf.exception.GenericServiceException;
import es.caib.concsv.logic.intf.model.DocumentContent;
import es.caib.concsv.logic.intf.model.DocumentInfo;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map.Entry;

public interface HashServiceInterface {

	DocumentInfo checkHash(String hash) throws GenericServiceException, DuplicatedHashException, DocumentNotExistException;
	/**
	 * Com {@link #checkHash(String)}, però només per descarregar l'original (#25): d'un document de la custòdia
	 * antiga no se'n validen les firmes a @firma ni se'n descarrega el PDF per validar-lo. La informació
	 * retornada no serveix per mostrar els signants ni per generar la còpia imprimible.
	 */
	DocumentInfo checkHashOriginal(String hash) throws GenericServiceException, DuplicatedHashException, DocumentNotExistException;
	DocumentInfo checkHashFromUUID(String uuid) throws DuplicatedHashException, DocumentNotExistException, GenericServiceException;
	DocumentContent getDocument(DocumentInfo documentInfo, Boolean packedFile) throws GenericServiceException, IOException;
	DocumentContent getPrintableDocument(DocumentInfo documentInfo, String lang) throws GenericServiceException, DuplicatedHashException, DocumentNotExistException, IOException;
	DocumentContent getEniDocument(DocumentInfo documentInfo) throws GenericServiceException;
	ArrayList<Entry<String, String>> getOptionalMetadata(String lang, DocumentInfo documentInfo);
	/** Indica si algun dels identificadors (UUID o CSV del document) és a la llista de documents exclosos de la descàrrega de l'original. */
	boolean isDocumentExclos(String... identificadors);

	void cacheClearExpiredFiles() throws IOException;

	// Per fer tests
	void setOldSaveKeepingService(OldSaveKeepingServiceInterface oldSaveKeepingService);
	void setNewDigitalArchiveService(NewDigitalArchiveServiceInterface newDigitalArchiveService);

}
