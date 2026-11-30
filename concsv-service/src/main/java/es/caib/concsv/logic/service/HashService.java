
package es.caib.concsv.logic.service;

import com.itextpdf.barcodes.BarcodeQRCode;
import com.itextpdf.io.font.constants.StandardFonts;
import com.itextpdf.io.image.ImageData;
import com.itextpdf.io.image.ImageDataFactory;
import com.itextpdf.kernel.colors.ColorConstants;
import com.itextpdf.kernel.colors.DeviceRgb;
import com.itextpdf.kernel.events.Event;
import com.itextpdf.kernel.events.IEventHandler;
import com.itextpdf.kernel.events.PdfDocumentEvent;
import com.itextpdf.kernel.exceptions.BadPasswordException;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.font.PdfFontFactory;
import com.itextpdf.kernel.geom.PageSize;
import com.itextpdf.kernel.geom.Rectangle;
import com.itextpdf.kernel.pdf.*;
import com.itextpdf.kernel.pdf.canvas.PdfCanvas;
import com.itextpdf.kernel.pdf.filespec.PdfFileSpec;
import com.itextpdf.kernel.pdf.xobject.PdfFormXObject;
import com.itextpdf.layout.Canvas;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Image;
import com.itextpdf.layout.element.Paragraph;
import com.itextpdf.layout.properties.HorizontalAlignment;
import es.caib.concsv.logic.annotation.ErrorInt;
import es.caib.concsv.logic.annotation.PerformanceInt;
import es.caib.concsv.logic.helper.CacheHelper;
import es.caib.concsv.logic.helper.DocumentsExclososHelper;
import es.caib.concsv.logic.helper.IntegracionsHelper;
import es.caib.concsv.logic.helper.SubsistemesHelper;
import es.caib.concsv.logic.helper.ConfigValues;
import es.caib.concsv.logic.intf.config.PropertyConfig;
import es.caib.concsv.logic.intf.enums.DocumentLocation;
import es.caib.concsv.logic.intf.enums.EniDocumentType;
import es.caib.concsv.logic.intf.enums.EniElaborationStatus;
import es.caib.concsv.logic.intf.enums.EniSignatureType;
import es.caib.concsv.logic.intf.enums.ExclusioImprimible;
import es.caib.concsv.logic.intf.exception.DocumentNotExistException;
import es.caib.concsv.logic.intf.exception.DuplicatedHashException;
import es.caib.concsv.logic.intf.exception.GenericServiceException;
import es.caib.concsv.logic.intf.model.DocumentContent;
import es.caib.concsv.logic.intf.model.DocumentInfo;
import es.caib.concsv.logic.intf.model.DocumentSigner;
import es.caib.concsv.logic.intf.qualifier.LogicService;
import es.caib.concsv.logic.intf.service.HashServiceInterface;
import es.caib.concsv.logic.intf.service.NewDigitalArchiveServiceInterface;
import es.caib.concsv.logic.intf.service.OldSaveKeepingServiceInterface;
import es.caib.concsv.logic.util.ErrorsEsperables;
import es.caib.concsv.logic.util.MyDocumentConverter;
import es.caib.concsv.logic.util.OptionalMetadataBlock;
import es.caib.concsv.logic.util.PrintableUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

import javax.annotation.security.PermitAll;
import javax.enterprise.context.ApplicationScoped;
import javax.inject.Inject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

@Slf4j
@ErrorInt
@PerformanceInt
@LogicService
@ApplicationScoped
public class HashService implements HashServiceInterface {

	private final Float paragraphLeading = 8f;
	private final Float headerLeading = 203f;
	private final Float leftIdentation = 0f;

	private static final int MARGIN_LEFT = 30;
	private static final int MARGIN_RIGTH = 25;
	private static final int MARGIN_TOP = 20;
	private static final int MARGIN_BOTTOM = 70;

	/**
	 * Path del logo, només per fixar-lo als tests. Si és null es llegeix de la configuració a cada
	 * ús (es pot canviar des del backoffice sense reiniciar), veure {@link #getLogoPath()}.
	 */
	private String logoPath;
	private PrintableUtils printableUtils = new PrintableUtils();
	/** Darrer valor no vàlid de {@code imprimible.exclusio} de què s'ha avisat (veure {@link #getExclusioImprimible()}). */
	private volatile String darrerValorExclusioInvalid;

	@Inject
	@LogicService
	private OldSaveKeepingServiceInterface oldSaveKeepingService;
	@Inject
	@LogicService
	private NewDigitalArchiveServiceInterface newDigitalArchiveService;
	@Inject private SubsistemesHelper subsistemesHelper;
	@Inject private IntegracionsHelper integracionsHelper;
	@Inject private CacheHelper cacheHelper;
	@Inject private ConfigValues configValues;
	@Inject private DocumentsExclososHelper documentsExclososHelper;

	@PermitAll
	public DocumentInfo checkHash(final String hash) throws GenericServiceException, DuplicatedHashException, DocumentNotExistException {
		return consultaHash(hash, true);
	}

	@PermitAll
	@Override
	public DocumentInfo checkHashOriginal(final String hash) throws GenericServiceException, DuplicatedHashException, DocumentNotExistException {
		return consultaHash(hash, false);
	}

	/**
	 * Consulta un document per CSV: primer a la memòria cau, després a l'Arxiu i, si no hi és, a la custòdia antiga.
	 * @param validarFirmes si és {@code false} (descàrrega de l'original, #25), d'un document de la custòdia antiga
	 *        no se'n validen les firmes a @firma. Aquesta informació també es desa a la memòria cau, perquè les
	 *        descàrregues repetides de l'original no tornin a consultar la custòdia, però una consulta que
	 *        necessita les firmes ({@code validarFirmes} a {@code true}) no la fa servir.
	 */
	private DocumentInfo consultaHash(final String hash, final boolean validarFirmes) throws GenericServiceException, DuplicatedHashException, DocumentNotExistException {
		Boolean hasError = true;
		long t0 = System.currentTimeMillis();
		try {
			Optional<DocumentInfo> documentInfoCache = Optional.empty();
			if (isCacheActiva()) {
				documentInfoCache = cacheHelper.getInfo(hash, false)
					.filter(info -> !validarFirmes || !Boolean.TRUE.equals(info.getSenseValidacioFirmes()));
			}
			if (documentInfoCache.isPresent()) {
				hasError = false;
				// Els flags es recalculen: la llista d'exclosos i la propietat imprimible.exclusio poden haver
				// canviat des que es va desar a la memòria cau.
				DocumentInfo cachedInfo = documentInfoCache.get();
				cachedInfo.setCsvExclos(isDocumentExclos(cachedInfo.getDocumentCode(), hash));
				aplicaExclusioImprimible(cachedInfo);
				return cachedInfo;
			}
			DocumentInfo documentInfoNewDigitalArchive = null;
			DocumentInfo documentInfoOldSaveKeeping = null;
			// Consulta a l'Arxiu Digital CAIB
			documentInfoNewDigitalArchive = null;
			Throwable newDigitalArchiveException = null;
			if (isConsultNewDigitalArchive()) {
				boolean isError = false;
				long t00 = System.currentTimeMillis();
				try {
					documentInfoNewDigitalArchive = newDigitalArchiveService.checkHash(hash);
				} catch (Exception ex) {
					isError = true;
					if (ex instanceof ExecutionException) {
						newDigitalArchiveException = ex.getCause();
					} else {
						newDigitalArchiveException = ex;
					}
				} finally {
					log.trace("\tConsulta del hash " + hash + " a l'arxiu digital: " + (isError ? "ERROR" : "OK") + " (" + (System.currentTimeMillis() - t00) + " ms)");
				}
			}
			// Consulta a la custòdia antiga si no l'ha trobat a l'Arxiu
			Throwable oldSafeKeepingException = null;
			if (documentInfoNewDigitalArchive == null
				&& isConsultOldSafeKeeping())
			{
				boolean isError = false;
				long t00 = System.currentTimeMillis();
				try {
					documentInfoOldSaveKeeping = oldSaveKeepingService.checkHash(hash, validarFirmes);
					if (documentInfoOldSaveKeeping == null
						|| !documentInfoOldSaveKeeping.getCorrectSafeKeeping())
					{
						throw new DocumentNotExistException();
					}
				} catch (Exception ex) {
					isError = true;
					oldSafeKeepingException = ex;
					if (ex.getCause() instanceof DuplicatedHashException) {
						String message = "Document duplicat a l'antiga custòdia!!!";
						throw new DuplicatedHashException(message);
					} else if (ex instanceof DocumentNotExistException) {
						String message = "El document amb hash " + hash + " no s'ha trobat a Custòdia Antiga.";
						hasError = false;
						throw new DocumentNotExistException(message);
					}
				} finally {
					log.trace("\tConsulta del hash " + hash + " a l'antiga custòdia: " + (isError ? "ERROR" : "OK") + " (" + (System.currentTimeMillis() - t00) + " ms)");
				}
			}
			DocumentInfo docInfo = null;
			if (documentInfoOldSaveKeeping != null) {
				log.debug("\tHash " + hash + " trobat a l'antiga custòdia.");
				docInfo = documentInfoOldSaveKeeping;
			}
			if (documentInfoNewDigitalArchive != null) {
				log.debug("\tHash " + hash + " trobat a l'arxiu digital.");
				docInfo = documentInfoNewDigitalArchive;
			}
			if (docInfo != null) {
				try {
					if ("pdf".equalsIgnoreCase(docInfo.getExtensionFormato()) ||
						"jpg".equalsIgnoreCase(docInfo.getExtensionFormato())) {
						docInfo.setPrintable(true);
					} else {
						MyDocumentConverter dc = new MyDocumentConverter(integracionsHelper);
						docInfo.setPrintable(dc.isExtensionSupported(docInfo.getExtensionFormato()));
					}
				} catch (Exception ex) {
					throw new GenericServiceException("Error comprovant si el document " + hash + " és imprimible", ex);
				}
				docInfo.setCsvExclos(isDocumentExclos(docInfo.getDocumentCode(), hash));
				aplicaExclusioImprimible(docInfo);
			} else {
				log.debug("\tHash " + hash + " no trobat.");
				// Si no s'ha trobat i s'ha produit excepció la enregistra i propaga
				if (newDigitalArchiveException != null) {
					throwAndLogHashException(hash, newDigitalArchiveException);
				} else if (oldSafeKeepingException != null) {
					throwAndLogHashException(hash, oldSafeKeepingException);
				}
			}
			hasError = false;
			if (isCacheActiva() && isFirmaValida(docInfo)) {
				cacheHelper.setInfo(hash, false, docInfo);
			}
			return docInfo;
		} catch (DocumentNotExistException ex) {
			hasError = false;
			throw new GenericServiceException(ex, false);
		} catch (GenericServiceException ex) {
			if (!ex.isLoggable()) {
				// Ja registrada per qui l'ha llançada: es propaga tal qual perquè el FrontResource tampoc la
				// torni a registrar amb la traça.
				throw ex;
			}
			log.error("Error al consultar el document amb hash {}", hash, ex);
			throw new GenericServiceException(ex);
		} catch (Exception ex) {
			log.error("Error al consultar el document amb hash {}", hash, ex);
			throw new GenericServiceException(ex);
		} finally {
			subsistemesHelper.addOperation(SubsistemesHelper.SubsistemesEnum.CHE, t0, hasError);
			log.debug("Consulta del hash " + hash + ": (" + (System.currentTimeMillis() - t0) + " ms)");
		}
	}

    @PermitAll
	//@RolesAllowed({"CSV_REST"})
	public DocumentInfo checkHashFromUUID(final String uuid) throws DocumentNotExistException, GenericServiceException {
		Boolean isError = true;
		long t0 = System.currentTimeMillis();
		try {
			Optional<DocumentInfo> documentInfoCache = Optional.empty();
			if (isCacheActiva()) {
				documentInfoCache = cacheHelper.getInfo(uuid, true);
			}
			if (documentInfoCache.isPresent()) {
				isError = false;
				// Els flags es recalculen: la llista d'exclosos i la propietat imprimible.exclusio poden haver
				// canviat des que es va desar a la memòria cau.
				DocumentInfo cachedInfo = documentInfoCache.get();
				cachedInfo.setCsvExclos(isDocumentExclos(uuid, cachedInfo.getHash()));
				aplicaExclusioImprimible(cachedInfo);
				return cachedInfo;
			}
			DocumentInfo documentInfo = this.newDigitalArchiveService.checkHashFromUUID(uuid, null);
			documentInfo.setCsvExclos(isDocumentExclos(uuid, documentInfo.getHash()));
			aplicaExclusioImprimible(documentInfo);
			isError = false;
			if (isCacheActiva() && isFirmaValida(documentInfo)) {
				cacheHelper.setInfo(uuid, true, documentInfo);
			}
			return documentInfo;
		}  catch (DocumentNotExistException ex) {
			isError = false;
			throw new GenericServiceException(ex, false);
		} catch (Exception ex) {
			log.error("Error al consultar document amb UUID {}", uuid, ex);
			throw new GenericServiceException(ex);
		} finally {
			subsistemesHelper.addOperation(SubsistemesHelper.SubsistemesEnum.CHE, t0, isError);
			log.debug("Consulta del uuid " + uuid + ": " + (Boolean.TRUE.equals(isError) ? "ERROR" : "OK") + " (" + (System.currentTimeMillis() - t0) + " ms)");
		}
	}

	@PermitAll
	public DocumentContent getDocument(DocumentInfo documentInfo, Boolean packedFile) throws GenericServiceException {
		boolean isError = false;
		long t0 = System.currentTimeMillis();
		try {
			DocumentContent documentContent = null;
			if (documentInfo.getDocumentLocation() == null)
				return null;
			Optional<DocumentContent> documentContentCache = Optional.empty();
			if (isCacheActiva()) {
				documentContentCache = cacheHelper.getContent(documentInfo.getCodi(), CacheHelper.CacheType.ORIGINAL, null);
			}
			if (documentContentCache.isPresent()) {
				return documentContentCache.get();
			}
			if (DocumentLocation.OldSaveKeeping.equals(documentInfo.getDocumentLocation())) {
				documentContent = this.oldSaveKeepingService.getDocument(documentInfo.getHash());
				if (!documentInfo.getDocumentName().toLowerCase().endsWith(".pdf"))
					documentContent.setFileName(documentInfo.getDocumentName() + ".pdf");
				else
					documentContent.setFileName(documentInfo.getDocumentName());
			} else if (DocumentLocation.NewDigitalArchive.equals(documentInfo.getDocumentLocation())) {
				documentContent = this.newDigitalArchiveService.getDocument(documentInfo.getDocumentCode(), packedFile);
			}
			subsistemesHelper.addSuccessOperation(SubsistemesHelper.SubsistemesEnum.ORI, System.currentTimeMillis() - t0);
			if (isCacheActiva() && documentContent != null) {
				cacheHelper.setContent(documentInfo.getCodi(), CacheHelper.CacheType.ORIGINAL, null, documentContent);
			}
			return documentContent;
		} catch (Exception ex) {
			isError = true;
			subsistemesHelper.addErrorOperation(SubsistemesHelper.SubsistemesEnum.ORI);
			if (ErrorsEsperables.isEsperable(ex)) {
				// Error del servei remot (404, 502, timeout...): una sola línia, i no es torna a registrar a dalt
				log.error("Error obtenint el document " + documentInfo.getCodi() + ": " + ErrorsEsperables.resum(ex));
				throw new GenericServiceException(ex, false);
			}
			log.error("Error obtenint el document " + documentInfo.getCodi(), ex);
			throw new GenericServiceException(ex);
		} finally {
			String identificador = documentInfo != null ?
				(DocumentLocation.NewDigitalArchive.equals(documentInfo.getDocumentLocation()) ?
					documentInfo.getDocumentCode() :
					documentInfo.getHash()) :
				"<null>";
			log.debug("Consulta del document " + identificador + ": " + (isError ? "ERROR" : "OK") + " (" + (System.currentTimeMillis() - t0) + " ms)");
		}
	}

	@PermitAll
	public DocumentContent getPrintableDocument(DocumentInfo documentInfo, String lang) throws GenericServiceException, IOException {
		// Abans de la memòria cau: hi pot haver una còpia imprimible desada abans d'excloure el document
		aplicaExclusioImprimible(documentInfo);
		if (Boolean.TRUE.equals(documentInfo.getImprimibleExclos())) {
			throw new GenericServiceException(
					"No es genera la versió imprimible del document " + documentInfo.getCodi() + " perquè " +
							(Boolean.TRUE.equals(documentInfo.getPortafoli()) ? "és un portafoli PDF" : "conté fitxers adjunts") +
							" (propietat " + PropertyConfig.PROP_IMPRIMIBLE_EXCLUSIO + "). Se'n pot descarregar l'original.",
					null,
					false);
		}
		boolean isError = false;
		long t0 = System.currentTimeMillis();
		try {
			Optional<DocumentContent> documentContentCache = Optional.empty();
			if (isCacheActiva()) {
				documentContentCache = cacheHelper.getContent(documentInfo.getCodi(), CacheHelper.CacheType.IMPRIMIBLE, lang);
			}
			if (documentContentCache.isPresent()) {
				return documentContentCache.get();
			}
			String fileExtension = documentInfo.getExtensionFormato().replace(".", "");
			DocumentContent documentContent = this.getDocument(documentInfo, false);
			log.debug("Document: " + documentInfo.getHash() + " MimeType: " + documentContent.getMimeType());
			if ("pdf".equalsIgnoreCase(fileExtension)) {
				if (Boolean.TRUE.equals(documentInfo.getMalformatted())) {
				    throw new GenericServiceException("Aquest document PDF està mal format o conté errors i no es pot generar la còpia autèntica imprimible.", null);
				}
				int numPages = printableUtils.getNumPages(documentContent.getContent());
				byte[] printableContent = printableUtils.pdfToPrintablePdf(
						documentContent.getContent(),
						getMetadataPdf(documentInfo, numPages, lang),
						documentInfo.getDownloadUrl(),
						documentInfo.getHash(),
						lang);
				documentContent.setContent(printableContent);
			} else if ("jpg".equalsIgnoreCase(fileExtension)) {
				byte[] printableContent = printableUtils.imgToPrintablePdf(
						documentContent.getContent(),
						getMetadataPdf(documentInfo, 1, lang),
						documentInfo.getDownloadUrl(),
						documentInfo.getHash(),
						lang);
				documentContent.setContent(printableContent);
			} else {
				MyDocumentConverter dconverter = new MyDocumentConverter(integracionsHelper);
				if (dconverter.isExtensionSupported(fileExtension)) {
					log.debug("Conversió " + fileExtension);
					byte[] pdfContent = dconverter.convertToPdf(documentContent.getContent(), fileExtension);
					int numPages = printableUtils.getNumPages(pdfContent);
					byte[] printableContent = printableUtils.pdfToPrintablePdf(
						pdfContent,
						getMetadataPdf(documentInfo, numPages, lang),
						documentInfo.getDownloadUrl(),
						documentInfo.getHash(),
						lang);
					documentContent.setContent(printableContent);
				} else {
					throw new GenericServiceException(String.format("Conversio no soportada, csv:%s ext:%s ", documentInfo.getHash(), fileExtension));
				}
			}
			// El doc de "versio imprimible" es sempre un pdf
			documentContent.setMimeType("application/pdf");
			String fileName = documentInfo.getDocumentName();
			if (!fileName.toLowerCase().endsWith(".pdf")) {
				fileName += ".pdf";
			}
			// S'afegeix _imprimible com a "nom" + "_imprimible" + ".pdf"
			fileName = fileName.substring(0, fileName.lastIndexOf(".")) + "_imprimible.pdf";
			documentContent.setFileName(fileName);
			if (isCacheActiva() && isFirmaValida(documentInfo)) {
				cacheHelper.setContent(documentInfo.getCodi(), CacheHelper.CacheType.IMPRIMIBLE, lang, documentContent);
			}
			return documentContent;
		} catch (BadPasswordException | InvalidPasswordException e) {
			isError = true;
			String errMsg = "El PDF está protegit amb contrasenya: " + documentInfo.getCodi() + ": " + e.getMessage();
			documentInfo.setHasPassword(true);
			throw new GenericServiceException(errMsg, e, false);
		} catch (Throwable th) {
			isError = true;
			String errMsg = "Error obtenint la versió imprimible del document " + documentInfo.getCodi() + ": " + th.getMessage();
			log.error(errMsg, th);
			throw new GenericServiceException(errMsg, th);
		} finally {
			subsistemesHelper.addOperation(SubsistemesHelper.SubsistemesEnum.IMP, t0, isError);
			String identificador = documentInfo != null ? documentInfo.getHash() : "<null>";
			log.debug("Consulta del document imprimible " + identificador + ": " + (isError ? "ERROR" : "OK") + " (" + (System.currentTimeMillis() - t0) + " ms)");
		}
	}

	@PermitAll
	//@RolesAllowed({"CSV_REST"})
	public DocumentContent getEniDocument(DocumentInfo documentInfo) throws GenericServiceException {
		Boolean isError = false;
		long t0 = System.currentTimeMillis();
		DocumentContent documentContent = null;
		try {
			if (documentInfo == null || documentInfo.getDocumentLocation() == null) {
				isError = null;
				return null;
			}
			if (documentInfo.getDocumentLocation().equals(DocumentLocation.OldSaveKeeping)) {
				throw new GenericServiceException("No es un document ENI");
			} else if (documentInfo.getDocumentLocation().equals(DocumentLocation.NewDigitalArchive)) {
				documentContent = this.newDigitalArchiveService.getEniDocument(documentInfo.getDocumentCode());
			}
		} catch (Exception ex) {
			isError = true;
			log.error("Error obtenint les dades ENI del document " + (documentInfo != null ? documentInfo.getHash() : "null") + ": " + ex.getMessage(), ex);
			throw new GenericServiceException(ex);
		} finally {
			subsistemesHelper.addOperation(SubsistemesHelper.SubsistemesEnum.ENI, t0, isError);
			String identificador = documentInfo != null ?
				(DocumentLocation.NewDigitalArchive.equals(documentInfo.getDocumentLocation()) ? documentInfo.getDocumentCode() : "<???>") :
				"<null>";
			log.debug("Consulta del document ENI " + identificador + ": " + (isError ? "ERROR" : "OK") + " (" + (System.currentTimeMillis() - t0) + " ms)");
		}
		return documentContent;
	}

	@PermitAll
	public ArrayList<Entry<String, String>> getOptionalMetadata(String lang, DocumentInfo documentInfo){
		OptionalMetadataBlock optMetaBlk;
		boolean isError = false;
		long t0 = System.currentTimeMillis();
		try {
			optMetaBlk = new OptionalMetadataBlock();
			return optMetaBlk.getMetadataLabels(lang, documentInfo.getMetadata());
		} catch (Exception e) {
			isError = true;
			log.error("Error obtenint les metadades del document " + (documentInfo != null ? documentInfo.getHash() : "null") + ": " + e.getMessage(), e);
			return new ArrayList<Entry<String, String>>();
		} finally {
			subsistemesHelper.addOperation(SubsistemesHelper.SubsistemesEnum.MET, t0, isError);
		}
	}

	/** Crea un document en memòria i hi afegeix les pàgiens resum de metadades.
	 * @param totalPages
	 * @throws IOException */
	private PdfDocument getMetadataPdf(DocumentInfo documentInfo, int totalPages, String lang) throws IOException {
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		PdfWriter writer = new PdfWriter(baos);
		PdfDocument metadataPdf = new PdfDocument(writer);
		Document documentM = new Document(metadataPdf);
		addMetadataPage(documentM, documentInfo, totalPages, lang);
		metadataPdf.close();
		ByteArrayInputStream bais = new ByteArrayInputStream(baos.toByteArray());
		PdfReader reader = new PdfReader(bais);
		metadataPdf = new PdfDocument(reader);
		return metadataPdf;
	}

	private PdfPage addMetadataPage(Document doc, DocumentInfo documentInfo, Integer totalPages, String lang)
			throws IOException {

		String electronicDocHeader = "DOCUMENT ELECTRÒNIC";
		String csvHeaderStr = "CODI SEGUR DE VERIFICACIÓ";
		String urlVerificationHeader = "ADREÇA DE VALIDACIÓ DEL DOCUMENT";
		String signerInfoHeader = "INFORMACIÓ DELS SIGNANTS";
		String metadataENIHeader = "METADADES ENI DEL DOCUMENT";
		String metadataHeader = "METADADES DEL DOCUMENT";
		String identifierLabel = "Identificador";
		String docNameLabel = "Nom del document";
		String organismLabel = "Òrgan";
		String adminLabel = "Administració";
		String citizenLabel = "Ciutadà";
		String originLabel = "Origen";
		String signerLabel = "Signant";
		String signerRepresentant = "(En representació de %s amb NIF / CIF %s)";
		String signatureDateLabel = "Data signatura";
		String advertenciaSignatura = "\"Data signatura\" és la data que tenia l'ordinador del signant en el moment de la signatura";
		String segellDateLabel = "Firma amb segell de temps";
		String docTypeLabel = "Tipus de document";
		String pagesLabel = "Pàgines";
		String ntiVersionLabel = "Versió NTI";
		String signatureTypeLabel = "Tipus de signatura";
		String elaborationStatusLabel = "Estat elaboració";
		String startDateLabel = "Data captura";
		String noteFootLabel = "Les evidències que garanteixen l'autenticitat, integritat i conservació a llarg termini del document es troben al gestor documental de la CAIB";
		String advertenciaComentaris ="ADVERTÈNCIA: Hi ha %d comentaris del document original que no s'han copiat a la versió impresa";
		String reasonLabel = "Raó";
        if ("es".equals(lang)) {
			electronicDocHeader = "DOCUMENTO ELECTRÓNICO";
			csvHeaderStr = "CÓDIGO SEGURO DE VERIFICACIÓN";
			urlVerificationHeader = "DIRECCIÓN DE VERIFICACIÓN DEL DOCUMENTO";
			signerInfoHeader = "INFORMACIÓN DE LOS FIRMANTES";
			metadataENIHeader = "METADATOS ENI DEL DOCUMENTO";
			metadataHeader = "METADATOS DEL DOCUMENTO";
			identifierLabel = "Identificador";
			docNameLabel = "Nombre del documento";
			organismLabel = "Órgano";
			adminLabel = "Administración";
			citizenLabel = "Ciudadano";
			signerRepresentant = "(En representación de %s con NIF / CIF %s)";
			originLabel = "Origen";
			signerLabel = "Firmante";
			signatureDateLabel = "Fecha firma: ";
			advertenciaSignatura = "\"Fecha de firma\" es la fecha que tenia el ordenador del firmante en el momento de la firma";
			segellDateLabel = "Firma con sello de tiempo";
			docTypeLabel = "Tipo de documento";
			pagesLabel = "Páginas";
			ntiVersionLabel = "Versión NTI";
			signatureTypeLabel = "Tipo de firma";
			elaborationStatusLabel = "Estado elaboración";
			startDateLabel = "Fecha captura";
			noteFootLabel = "Las evidencias que garantizan la autenticidad, integridad y conservación a llargo plazo del documento se encuentran en el gestor documental de la CAIB";
			advertenciaComentaris ="ADVERTENCIA: Hay %d comentarios del document original que no se han copiado a la versión impresa";
            reasonLabel = "Razón";
		}

		log.debug("Pàgina metadades");

		PdfPage page = doc.getPdfDocument().addNewPage(new PageSize(PageSize.A4));

		// Handler per comptar el número total de salts de pàgina
        CanviPaginaEventHandler canviPaginaHandler = new CanviPaginaEventHandler();
        doc.getPdfDocument().addEventHandler(PdfDocumentEvent.INSERT_PAGE, canviPaginaHandler);

		doc.setMargins(MARGIN_TOP, MARGIN_RIGTH, MARGIN_BOTTOM, MARGIN_LEFT);

		try {
			PdfCanvas pdfCanvas = new PdfCanvas(page);
			ImageData imageData = ImageDataFactory.create(getLogoPath());
			Image image = new Image(imageData);
			image.scaleToFit(150f, 150f);
			Canvas canvas = new Canvas(pdfCanvas,  page.getPageSize());
			canvas.add(image.setFixedPosition(20, PageSize.A4.getHeight() - image.getImageScaledHeight() - 30));
			canvas.close();
		} catch (IOException | com.itextpdf.io.exceptions.IOException e) {
			// iText llança la seva pròpia IOException (no comprovada) si no troba la imatge o el
			// format no és suportat (p. ex. SVG): el document es genera sense logo.
			log.error("No s'ha pogut carregar el logo " + getLogoPath() + ": " + e.getMessage());
		}

		// Estableix la tipografia
		doc.setFont(PdfFontFactory.createFont(StandardFonts.HELVETICA));

		PdfFont defaultFont = PdfFontFactory.createFont(StandardFonts.HELVETICA);
		PdfFont defaultBoldFont = PdfFontFactory.createFont(StandardFonts.HELVETICA_BOLD);
		PdfFont urlFont = PdfFontFactory.createFont(StandardFonts.COURIER);

		// Paràgraf de capçalera
		Paragraph header = new Paragraph(electronicDocHeader)
				.setFontSize(18.0f)
				.setFont(defaultBoldFont)
				.setFontColor(new DeviceRgb(203, 2, 62))
				.setMarginTop(headerLeading)
				.setMarginBottom(10)
				.setFixedLeading(paragraphLeading)
				.setMarginLeft(leftIdentation);
		doc.add(header);


		setDocumnentParagraph(doc, csvHeaderStr, 9.0f, defaultBoldFont);

		setDocumnentParagraph(doc, documentInfo.getHash(), 9.0f, defaultFont);

		setDocumnentParagraph(doc, urlVerificationHeader, 9.0f, defaultBoldFont);

		setDocumnentParagraph(doc, documentInfo.getDownloadUrl(), 8.0f, urlFont);

		Boolean addedHeader = false;
		Boolean conteDataFirma = false;
		Integer signerNumber = 1;
		for (DocumentSigner sig : documentInfo.getSigners()) {
			if (!addedHeader) {
				setDocumnentParagraph(doc, signerInfoHeader, 9.0f, defaultBoldFont);
				addedHeader = true;
			}

			setDocumnentParagraph(doc, signerLabel, 9.0f, defaultBoldFont);

			// Certificat d'empleat públic
			if (sig.getSignerCN() != null)
				setDocumnentParagraph(doc, sig.getSignerCN(), 9.0f, defaultFont);

			// Informació del representat
			if (sig.isRepresentat()) {
				String inforRepresentat = String.format(signerRepresentant, sig.getRepresentatRaoSocial(), sig.getRepresentatNifCif());
				setDocumnentParagraph(doc, inforRepresentat, 9.0f, defaultFont);
			}

			// Certificats amb segell
			if (sig.getSistemaComponent() != null)
				setDocumnentParagraph(doc, sig.getSistemaComponent(), 9.0f, defaultFont);

			if (sig.getPuesto() != null)
				setDocumnentParagraph(doc, sig.getPuesto(), 9.0f, defaultFont);

			if (sig.getSignerOU() != null)
				setDocumnentParagraph(doc, sig.getSignerOU(), 9.0f, defaultFont);

			if (sig.getSignerO() != null)
				setDocumnentParagraph(doc, sig.getSignerO(), 9.0f, defaultFont);

			Paragraph pSigner = new Paragraph();
			doc.add(pSigner);

			if (sig.getDataSignatura() != null) {
				setDocumnentParagraph(doc, signatureDateLabel + ": " + sig.getDataSignatura(), 9.0f, defaultFont);
				conteDataFirma = true;
			}

			if (conteDataFirma) {
				setDocumnentParagraph(doc, advertenciaSignatura, 9.0f, defaultBoldFont);
			}

            if (sig.getReason() != null)
                setDocumnentParagraph(doc, reasonLabel + ": " + sig.getReason(), 9.0f, defaultFont);

			if (signerNumber < documentInfo.getSigners().size()) {
				// Separador entre sigants
				setDocumnentParagraph(doc, "***", 9.0f, defaultFont);
			}

			signerNumber++;
		}

		if (documentInfo.getDarrerSegell() != null)
			setDocumnentParagraph(doc, segellDateLabel + ": " + documentInfo.getDarrerSegell(), 9.0f, defaultBoldFont);

		Boolean isNewDigitalArchive = (documentInfo.getDocumentLocation().equals(DocumentLocation.NewDigitalArchive)
				? true
				: false);
		if (isNewDigitalArchive)
			setDocumnentParagraph(doc, metadataENIHeader, 9.0f, defaultBoldFont);
		else
			setDocumnentParagraph(doc, metadataHeader, 9.0f, defaultBoldFont);

		if (documentInfo.getEniDocumentId() != null)
			setDocumnentParagraph(doc, identifierLabel + ": " + documentInfo.getEniDocumentId(), 9.0f, defaultFont);

		setDocumnentParagraph(doc, docNameLabel + ": " + documentInfo.getDocumentName(), 9.0f, defaultFont);

		if (isNewDigitalArchive) {
			String ntiVersion = (documentInfo.getEniNtiVersion() != null ? documentInfo.getEniNtiVersion() : "-");
			setDocumnentParagraph(doc, ntiVersionLabel + ": " + ntiVersion, 9.0f, defaultFont);

			EniDocumentType edt = documentInfo.getEniDocumentType();
			String edtStr = "-";
			if (edt != null)
				edtStr = edt.getDescription(lang);
			setDocumnentParagraph(doc, docTypeLabel + ": " + edtStr, 9.0f, defaultFont);

			EniElaborationStatus es = documentInfo.getEniElaborationStatus();
			String esStr = "-";
			if (es != null)
				esStr = es.getDescription(lang);
			setDocumnentParagraph(doc, elaborationStatusLabel + ": " + esStr, 9.0f, defaultFont);

			String organ = (documentInfo.getEniOrgan() != null ? documentInfo.getEniOrgan() : "-");
			setDocumnentParagraph(doc, organismLabel + ": " + organ, 9.0f, defaultFont);

			String startDateStr = (documentInfo.getDatacaptura() != null ? documentInfo.getDatacaptura() : "-");
			setDocumnentParagraph(doc, startDateLabel + ": " + startDateStr, 9.0f, defaultFont);

			String origin = documentInfo.getEniOrigin();
			String originStr = "-";
			if (origin != null) {
				if ("1".equals(origin)) {
					originStr = adminLabel;
				} else {
					originStr = citizenLabel;
				}
			}
			setDocumnentParagraph(doc, originLabel + ": " + originStr, 9.0f, defaultFont);

			EniSignatureType st = documentInfo.getEniSignType();
			String stStr = "-";
			if (st != null)
				stStr = st.getDescription();
			setDocumnentParagraph(doc, signatureTypeLabel + ": " + stStr, 9.0f, defaultFont);

			for (Entry<String, String> e : getOptionalMetadata(lang, documentInfo)) {
				setDocumnentParagraph(doc, e.getKey() + ": " + e.getValue(), 9.0f, defaultFont);
			}

		} else { // Custodia antiga
			String startDateStr = (documentInfo.getDatacaptura() != null ? documentInfo.getDatacaptura() : "-");
			setDocumnentParagraph(doc, startDateLabel + ": " + startDateStr, 9.0f, defaultFont);
			setDocumnentParagraph(doc, noteFootLabel, 9.0f, defaultFont);
		}

		setDocumnentParagraph(doc, pagesLabel + ": " + (totalPages + doc.getPdfDocument().getNumberOfPages()), 9.0f, defaultFont);

		return page;
	}

	private void setDocumnentParagraph(Document doc, String text, float fontSize, PdfFont font) throws IOException {
		Paragraph p = new Paragraph(text)
				.setFontSize(fontSize)
				.setFont(font);
		p.setFixedLeading(paragraphLeading);
		p.setFirstLineIndent(leftIdentation);
		doc.add(p);
	}

	private void setFooterPage(
			Document document,
			PdfPage pdfPage,
			DocumentInfo documentInfo,
			Integer totalPages,
			Integer actualPage,
			String lang) throws IOException {

		Rectangle pageSize = pdfPage.getPageSize();

		String urlValidationLabel = "Aquesta és una còpia autèntica imprimible d'un document electrònic. Podeu comprovar la seva validesa al següent enllaç";
		String csvLabel = "CSV";
		String pageLabel = "Pàgina";
		String validationQRLabel = "QR de validació";
		if ("es".equals(lang)) {
			urlValidationLabel = "Esta es una copia auténtica imprimible de un documento electrónico. Puede comprobar su validez en el siguiente enlace";
			csvLabel = "CSV";
			pageLabel = "Página";
			validationQRLabel = "QR de validación";
		}

		// Generar QR
		BarcodeQRCode qrCode = new BarcodeQRCode(documentInfo.getDownloadUrl());
		PdfFormXObject qrCodeObject = qrCode.createFormXObject(ColorConstants.BLACK, document.getPdfDocument());
		Image qrCodeImage = new Image(qrCodeObject).setWidth(40).setHeight(40);
		float xQR = pageSize.getLeft() + 30;
		float yQR = pageSize.getBottom() + 26;
		qrCodeImage.setFixedPosition(xQR, yQR);

		PdfCanvas pdfCanvas = new PdfCanvas(pdfPage);
		Canvas canvas = new Canvas(pdfCanvas,  pageSize);
		canvas.add(qrCodeImage);


		// Afegir informació
		Float xMeta = pageSize.getLeft() + 40;
		Float yMeta = pageSize.getBottom();

		float fontSize = 8f;

		// Adreça de validació:
		Paragraph p = new Paragraph (urlValidationLabel + ":")
							.setFontSize(fontSize)
							.setFixedPosition(actualPage, xMeta + 36, yMeta + 52, 800);

		canvas.add(p);

		// enllaç al ConCSV
		p = new Paragraph (documentInfo.getDownloadUrl())
				.setFontSize(fontSize)
				.setFixedPosition(actualPage, xMeta + 36, yMeta + 39, 600);
		canvas.add(p);
		// CSV
		p = new Paragraph (csvLabel + ": " + documentInfo.getHash())
				.setFontSize(fontSize)
				.setFixedPosition(actualPage, xMeta + 36, yMeta + 26, 600);
		canvas.add(p);

		// Número de pàgina actual / total
		p = new Paragraph (String.format("%s %d/%d", pageLabel, actualPage, totalPages))
				.setHorizontalAlignment(HorizontalAlignment.RIGHT)
				.setFontSize(fontSize)
				.setFixedPosition(actualPage, pageSize.getWidth() - 73, yMeta + 26, 600);
		canvas.add(p);

		canvas.close();
	}

	private void copyPdfAttachments(PdfDocument srcPdf, PdfDocument destPdf) throws IOException {


		PdfDictionary rootDest = destPdf.getCatalog().getPdfObject();
		PdfDictionary namesDest = rootDest.getAsDictionary(PdfName.Names);
		if (namesDest == null) {
			namesDest = new PdfDictionary();
			rootDest.put(PdfName.Names, namesDest);
		}
		PdfDictionary embeddedFilesDest = namesDest.getAsDictionary(PdfName.EmbeddedFiles);
		if (embeddedFilesDest == null) {
			embeddedFilesDest = new PdfDictionary();
			namesDest.put(PdfName.EmbeddedFiles, embeddedFilesDest);
		}
		PdfArray filesArrayDest = embeddedFilesDest.getAsArray(PdfName.Names);
		if (filesArrayDest == null) {
			filesArrayDest = new PdfArray();
			embeddedFilesDest.put(PdfName.Names, filesArrayDest);
		}

		PdfDictionary root = srcPdf.getCatalog().getPdfObject();
		if (root != null) {
			PdfDictionary documentnames = root.getAsDictionary(PdfName.Names);
			if (documentnames != null) {
				PdfDictionary embeddedfiles = documentnames.getAsDictionary(PdfName.EmbeddedFiles);
				if (embeddedfiles != null ) {
					PdfArray filespecs = embeddedfiles.getAsArray(PdfName.Names);
					if (filespecs != null ) {
						for (int i = 0; i < filespecs.size(); i += 2) {
							PdfDictionary fileSpec = filespecs.getAsDictionary(i + 1);
							PdfDictionary ef = fileSpec.getAsDictionary(PdfName.EF);
							if (ef != null) {
								PdfStream fileStream = ef.getAsStream(PdfName.F);
								if (fileStream != null) {
									String embeddedFileName = fileSpec.get(PdfName.F).toString();
							        PdfFileSpec spec = PdfFileSpec.createEmbeddedFileSpec(
							        		destPdf,
							        		fileStream.getBytes(),
							                null,
							                embeddedFileName,
							                null,
							                embeddedFilesDest,
							                null);
							        destPdf.addFileAttachment(embeddedFileName, spec);
								}
							}
						}
					}
				}
			}
		}
	}

	private void throwAndLogHashException(
			String hash,
			Throwable ex) throws DuplicatedHashException, DocumentNotExistException, GenericServiceException {
		if (ex instanceof DuplicatedHashException) {
			throw (DuplicatedHashException)ex;
		} else if (ex instanceof DocumentNotExistException) {
			throw (DocumentNotExistException)ex;
		} else if (ex instanceof GenericServiceException) {
			// Si no és "loggable", el servei que l'ha llançada ja l'ha registrat
			if (((GenericServiceException) ex).isLoggable()) {
				log.error("Error al consultar document amb hash: " + hash, ex.getCause());
			}
			throw (GenericServiceException)ex;
		} else {
			log.error("Error al consultar document", ex);
			String message = "Excepció en el servei del nou arxiu digital";
			throw new GenericServiceException(message, ex);
		}
	}

	/** Indica si la memòria cau de documents està activa (propietat {@code cache.activa}). */
	private boolean isCacheActiva() {
		return configValues.getBoolean(PropertyConfig.PROP_CACHE_ACTIVA, false);
	}

	/** Indica si es consulta a l'antic sistema de custòdia (propietat {@code consult.oldSafeKeeping}). */
	private boolean isConsultOldSafeKeeping() {
		return configValues.getBoolean(PropertyConfig.PROP_CONSULT_OLD_SAFEKEEPING, false);
	}

	/** Indica si es consulta al nou arxiu digital (propietat {@code consult.newDigitalArchive}). */
	private boolean isConsultNewDigitalArchive() {
		return configValues.getBoolean(PropertyConfig.PROP_CONSULT_NEW_DIGITAL_ARCHIVE, false);
	}

	/** Indica si algun dels identificadors (UUID o CSV) és a la llista de documents exclosos de la descàrrega de l'original. */
	@PermitAll
	@Override
	public boolean isDocumentExclos(String... identificadors) {
		return documentsExclososHelper.isExclos(identificadors);
	}

	/**
	 * Decideix si s'exclou de la còpia autèntica imprimible un PDF portafoli o amb fitxers adjunts,
	 * segons la propietat {@code imprimible.exclusio} (#18), i n'informa {@code imprimibleExclos} i
	 * {@code printable}. Es crida a cada consulta, també quan el document ve de la memòria cau, perquè
	 * la propietat es pot canviar des del backoffice. S'ha de cridar després d'informar
	 * {@code csvExclos}: els documents exclosos de la descàrrega de l'original funcionen com abans.
	 */
	void aplicaExclusioImprimible(DocumentInfo documentInfo) {
		boolean portafoli = Boolean.TRUE.equals(documentInfo.getPortafoli());
		boolean fitxersAdjunts = Boolean.TRUE.equals(documentInfo.getFitxersAdjunts());
		if (!portafoli && !fitxersAdjunts) {
			documentInfo.setImprimibleExclos(false);
			return;
		}
		boolean exclos = !Boolean.TRUE.equals(documentInfo.getCsvExclos())
				&& getExclusioImprimible().exclou(portafoli, fitxersAdjunts);
		documentInfo.setImprimibleExclos(exclos);
		// Només els PDF tenen aquests flags, i un PDF sempre és imprimible si no s'exclou
		documentInfo.setPrintable(!exclos);
	}

	/** Valor de la propietat {@code imprimible.exclusio}; si no és vàlid s'avisa i s'aplica el valor per defecte. */
	ExclusioImprimible getExclusioImprimible() {
		String valor = configValues.get(PropertyConfig.PROP_IMPRIMIBLE_EXCLUSIO);
		if (valor == null || valor.trim().isEmpty()) {
			return ExclusioImprimible.PER_DEFECTE;
		}
		Optional<ExclusioImprimible> exclusio = ExclusioImprimible.fromValor(valor);
		if (!exclusio.isPresent() && !valor.equals(darrerValorExclusioInvalid)) {
			// S'avisa un sol cop per valor, no a cada consulta
			darrerValorExclusioInvalid = valor;
			log.warn(
					"El valor \"{}\" de la propietat {} no és vàlid (valors: {}); s'aplica {}",
					valor,
					PropertyConfig.PROP_IMPRIMIBLE_EXCLUSIO,
					Arrays.toString(ExclusioImprimible.values()),
					ExclusioImprimible.PER_DEFECTE);
		}
		return exclusio.orElse(ExclusioImprimible.PER_DEFECTE);
	}

	@Override
	public void cacheClearExpiredFiles() throws IOException {
		if (isCacheActiva()) {
			log.debug("Netejant cache de documents de l'arxiu...");
			int deletedCount = cacheHelper.cleanExpired();
			log.debug("...neteja de cache de documents finalitzada. S'han eliminat {} documents.", deletedCount);
		}
	}

	/** Mètodes per fer tests */

	@Override
	public void setOldSaveKeepingService(OldSaveKeepingServiceInterface oldSaveKeepingService) {
		this.oldSaveKeepingService = oldSaveKeepingService;
	}

	@Override
	public void setNewDigitalArchiveService(NewDigitalArchiveServiceInterface newDigitalArchiveService) {
		this.newDigitalArchiveService = newDigitalArchiveService;
	}

	public void setSubsistemesHelper(SubsistemesHelper subsistemesHelper) {
		this.subsistemesHelper = subsistemesHelper;
	}

	public void setIntegracionsHelper(IntegracionsHelper integracionsHelper) {
		this.integracionsHelper = integracionsHelper;
	}

	/** Path del logo: el fixat als tests o, si no, el de la configuració (llegit a cada ús). */
	public String getLogoPath() {
		return logoPath != null ? logoPath : configValues.get(PropertyConfig.PROP_LOGO_PATH, "");
	}

	public void setLogoPath(String logoPath) {
		this.logoPath = logoPath;
	}

	public void setDocumentsExclososHelper(DocumentsExclososHelper documentsExclososHelper) {
		this.documentsExclososHelper = documentsExclososHelper;
	}

	public void setConfigValues(ConfigValues configValues) {
		this.configValues = configValues;
	}

	public void setCacheHelper(CacheHelper cacheHelper) {
		this.cacheHelper = cacheHelper;
	}

	boolean isFirmaValida(DocumentInfo documentInfo) {
		if (documentInfo != null && documentInfo.getSigners() != null) {
			return documentInfo.getSigners().stream()
				.noneMatch(s -> DocumentSigner.CERTIFICATE_ERROR.equals(s.getSignerCN()));
		}
		return true;
	}

	/** Classe privada per detectar els canvis de pàgina durant l'edició de la pàgina resum
	 * per tenir el total de pàgines noves correcte. Un cop finalitzada l'edició de la pàgina
	 * resum permet consultar el total d'events de canvi de pàgines produïts.
	 *
	 */
	private static class CanviPaginaEventHandler implements IEventHandler {

		private int canvisPagina = 0;

		public int getCanvisPagina() {
			return canvisPagina;
		}

		@Override
		public void handleEvent(Event currentEvent) {
			PdfDocumentEvent documentEvent = (PdfDocumentEvent) currentEvent;
			canvisPagina++;
		}
	}
}
