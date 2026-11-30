package es.caib.concsv.logic.service;

import com.itextpdf.kernel.exceptions.BadPasswordException;
import es.caib.comanda.ms.salut.helper.IntegracioApp;
import es.caib.concsv.logic.annotation.ErrorInt;
import es.caib.concsv.logic.annotation.PerformanceInt;
import es.caib.concsv.logic.helper.IntegracionsHelper;
import es.caib.concsv.logic.helper.ConfigValues;
import es.caib.concsv.logic.intf.config.PropertyConfig;
import es.caib.concsv.logic.intf.enums.DocumentLocation;
import es.caib.concsv.logic.intf.exception.DuplicatedHashException;
import es.caib.concsv.logic.intf.exception.GenericServiceException;
import es.caib.concsv.logic.intf.model.DocumentContent;
import es.caib.concsv.logic.intf.model.DocumentInfo;
import es.caib.concsv.logic.intf.model.DocumentSigner;
import es.caib.concsv.logic.intf.qualifier.LogicService;
import es.caib.concsv.logic.intf.service.OldSaveKeepingServiceInterface;
import es.caib.concsv.logic.util.PdfSignerUtils;
import es.caib.concsv.logic.util.StrUtils;
import es.caib.concsv.logic.util.ErrorsEsperables;
import es.caib.concsv.logic.util.ValidacioFirmaUtils;
import org.apache.axis.client.Call;
import org.apache.axis.client.Service;
import org.apache.commons.lang3.StringUtils;
import org.apache.log4j.Logger;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.tika.Tika;
import org.dom4j.Document;
import org.dom4j.DocumentHelper;
import org.dom4j.Node;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import javax.annotation.security.PermitAll;
import javax.enterprise.context.ApplicationScoped;
import javax.inject.Inject;
import javax.xml.namespace.QName;
import java.text.SimpleDateFormat;
import java.util.*;

@ErrorInt
@PerformanceInt
@LogicService
@ApplicationScoped
public class OldSaveKeepingService implements OldSaveKeepingServiceInterface {

    @Inject @ConfigProperty(name = PropertyConfig.PROP_OLD_SAVEKEEPING_ENDPOINT)
    private String endpoint;
    @Inject @ConfigProperty(name = PropertyConfig.PROP_QUERY_URL)
    private String queryUrl;

    private Logger log = Logger.getLogger(this.getClass());
    private SimpleDateFormat sdf = new SimpleDateFormat("dd-MM-yyyy HH:mm:ss 'GMT'Z");

	@Inject private IntegracionsHelper integracionsHelper;
	@Inject private ConfigValues configValues;

    @PermitAll
    public DocumentInfo checkHash(String hash) throws GenericServiceException, DuplicatedHashException {
    	return checkHash(hash, true);
    }

    @PermitAll
    public DocumentInfo checkHash(String hash, boolean validarFirmes) throws GenericServiceException, DuplicatedHashException {
		long t0 = System.currentTimeMillis();
		Throwable error = null;
        try {
        	hash = hash.trim();
            // TODO: Es poden subtituir les crides amb Axis 1.4?
            Service service = new Service();
            Call call = (Call) service.createCall();
            call.setTargetEndpointAddress( new java.net.URL(this.endpoint) );
            call.setOperationName(new QName(this.endpoint, "consultarCustodiaXMLPorHash"));
            // Timeout de 60s
            Integer timeout = getTimeoutPropertyValue();
            if (timeout != null) {
                call.setTimeout(timeout);
            }
            byte[] ret = (byte[]) call.invoke( new Object[] { hash } );


            Document document = DocumentHelper.parseText(new String(ret));
            //log.debug(new String(ret));
            DocumentInfo documentInfo = new DocumentInfo();
            Node correctSafeKeepingNode = document.selectSingleNode("/vcd:ViewCustodiaData/vcd:CustodiaOK");
            documentInfo.setCorrectSafeKeeping(getBooleanFromNode(correctSafeKeepingNode));
            Node validHierarchyNode = document.selectSingleNode("/vcd:ViewCustodiaData/vcd:JerarquiaValida");
            documentInfo.setValidHierarchy(getBooleanFromNode(validHierarchyNode));
            Node verifiedHierarchyNode = document.selectSingleNode("/vcd:ViewCustodiaData/vcd:JerarquiaVerificada");
            documentInfo.setVerifiedHierarchy(getBooleanFromNode(verifiedHierarchyNode));
            Node externalCodeNode = document.selectSingleNode("/vcd:ViewCustodiaData/vcd:Documento/vcd:CodigoExterno");
            documentInfo.setDocumentCode(getStringFromNode(externalCodeNode));
            Node documentNameNode = document.selectSingleNode("/vcd:ViewCustodiaData/vcd:Documento/vcd:Nombre");
            String fileName = StrUtils.normalizeString(getStringFromNode(documentNameNode));
            if (!fileName.endsWith(".pdf")) fileName += ".pdf"; // problemes amb iexplorer antics si no tenen extensió
            documentInfo.setDocumentName(fileName);
            Node documentClassNode = document.selectSingleNode("/vcd:ViewCustodiaData/vcd:Documento/vcd:Clase");
            documentInfo.setDocumentType(getStringFromNode(documentClassNode));
            //List<Node> signerNodeList = document.selectNodes("/vcd:ViewCustodiaData/vcd:Sellos/vcd:Sello");

            List<DocumentSigner> documentSignerList = new ArrayList<>();
            List<Node> signerNodeList = document.selectNodes("/vcd:ViewCustodiaData/vcd:Firmantes/vcd:Firmante");
            for (Node signerNode : signerNodeList) {
                DocumentSigner documentSigner = new DocumentSigner();
                Node signerCNNode = signerNode.selectSingleNode("vcd:FirmanteCN");
                String strSignerName = getStringFromNode(signerCNNode);
                int index = strSignerName.indexOf(" - ");
                strSignerName = strSignerName.substring(0, (index == -1)? strSignerName.length(): index); // A partir del guió hi ha el dni que no ha de sortir. A l'espera d'una integració amb @firma
                documentSigner.setSignerCN(strSignerName);

                Node signerOUNode = signerNode.selectSingleNode("vcd:FirmanteOU");
                documentSigner.setTipoCertificat(getStringFromNode(signerOUNode));
                Node signerOU2Node = signerNode.selectSingleNode("vcd:FirmanteOU2");
                documentSigner.setSignerOU(getStringFromNode(signerOU2Node));
                Node signerTNode = signerNode.selectSingleNode("vcd:FirmanteT");
                documentSigner.setSignerT(getStringFromNode(signerTNode));
                Node signerONode = signerNode.selectSingleNode("vcd:FirmanteO");
                documentSigner.setSignerO(getStringFromNode(signerONode));
                Node signerCIFNode = signerNode.selectSingleNode("vcd:FirmanteCIF");
                documentSigner.setSignerCIF(getStringFromNode(signerCIFNode));
                //documentSigner.setDataSignatura(dataSignatura);
                //documentSigner.setDataSegell(dataSegell);
                documentSignerList.add(documentSigner);
            }
            documentInfo.setSigners(documentSignerList);

            List<Node> sellosNodeList = document.selectNodes("/vcd:ViewCustodiaData/vcd:Sellos/vcd:Sello");
            for (Node selloNode : sellosNodeList) {

                Node tipoSelloNode = selloNode.selectSingleNode("vcd:TipoSello");
                String strTipoSello = getStringFromNode(tipoSelloNode);
                Node fechaSelloNode = selloNode.selectSingleNode("vcd:FechaSello");
                String strFechaSello = getStringFromNode(fechaSelloNode);
                // Format: <vcd:FechaSello>31/03/2020 13:48</vcd:FechaSello>
                SimpleDateFormat sdfParse = new SimpleDateFormat("dd/MM/yyyy HH:mm");
                //sdf.setTimeZone(TimeZone.getTimeZone("UTC")); //Esta comentat pq ja es una hora local
                if ("FIRMANTE".equals(strTipoSello)) {
                	documentInfo.setDarrerSegell(sdf.format(sdfParse.parse(strFechaSello)));
                }else if ("CUSTODIA".equals(strTipoSello)){
                	documentInfo.setDatacaptura(sdf.format(sdfParse.parse(strFechaSello)));
                }
            }

            documentInfo.setHash(hash);
            documentInfo.setDocumentLocation(DocumentLocation.OldSaveKeeping);

            // A custodia nomes hi ha pdf's
            documentInfo.setExtensionFormato("pdf");

            String downloadUrl = queryUrl + documentInfo.getHash();
            documentInfo.setDownloadUrl(downloadUrl);

            if (!validarFirmes) {
            	// Descàrrega de l'original (#25): no cal validar les firmes. Així no es crida @firma ni es
            	// descarrega el PDF dues vegades de la custòdia (aquí per validar-lo i després per servir-lo).
            	documentInfo.setSenseValidacioFirmes(true);
            	return documentInfo;
            }
            byte[] pdfSource = getDocument(hash).getContent();
            try {
                ValidacioFirmaUtils validacio = new ValidacioFirmaUtils("hash:" + hash, integracionsHelper, configValues);
                validacio.setDocument(pdfSource);
                documentInfo.setSigners(validacio.validaFirma());
            } catch (Exception ex) {
            	if (ErrorsEsperables.isEsperable(ex)) {
            		// p. ex. 413 Request Entity Too Large o timeout d'aFirma: es continua sense validar les firmes
            		log.error("Error en la validació de firmes del document " + hash + ": " + ErrorsEsperables.resum(ex));
            	} else {
            		log.error("Error en la validació de firmes del document " + hash, ex);
            	}
            	DocumentSigner docSigner = new DocumentSigner();
            	docSigner.setSignerCN(DocumentSigner.CERTIFICATE_ERROR);
            	documentInfo.getSigners().add(docSigner);
            }
            // Parsetjam el pdf per obtenir la data de signatura
            if ("pdf".equalsIgnoreCase(documentInfo.getExtensionFormato())) {
 				// Per obtenir la data de firma del pdf, en el cas PADES
 				try {
					PdfSignerUtils pdfUtil = new PdfSignerUtils(pdfSource);
					ArrayList<DocumentSigner> padesSignners = pdfUtil.getPdfSigners(documentInfo);
					HashSet<String> hs = new HashSet<String>(); // Si es el mateix segell no el tornam a posar
				    for (DocumentSigner ds : documentInfo.getSigners())
						for (DocumentSigner ds2 : padesSignners) {
							if (ds.getSignerCN()!= null && ds2.getSignerCN()!= null && ds.getSignerCN().startsWith(ds2.getSignerCN()) ||
								ds.getSignerCN()!= null && ds2.getSignerCN()!= null && ds2.getSignerCN().startsWith(ds.getSignerCN()) ||
								ds.getIdEuropeu() != null && ds2.getIdEuropeu()!= null && ds.getIdEuropeu().equals(ds2.getIdEuropeu())
									&& !hs.contains(ds2.getDataSignatura()))
							//&& ds.getDataSignatura() == null
							{
								ds.setDataSegell(ds2.getDataSegell());
								ds.setDataSignatura(ds2.getDataSignatura());
                                ds.setReason(ds2.getReason());
								hs.add(ds2.getDataSignatura());  //Recordam si ja ha estat emprada
							}
					}
				} catch (BadPasswordException | InvalidPasswordException e) {
					log.debug("\tDocument amb constrasenya: " + hash + ".");
					documentInfo.setHasPassword(true);
				}
 	            Long darrerSegell = 0L;
 	            SimpleDateFormat sdf = new SimpleDateFormat("dd-MM-yyyy HH:mm:ss 'GMT'Z");
 	            for (DocumentSigner d : documentInfo.getSigners()) {
 	            	if (d.getDataSegell() != null)
 	            		darrerSegell = Math.max(darrerSegell, sdf.parse(d.getDataSegell()).getTime());
 	            }
 	            if (darrerSegell != 0) documentInfo.setDarrerSegell(sdf.format(new Date(darrerSegell)));
 	            // Ordenam els firmants per data de la signatura descendent i nom en cas que no tinguin data
 		        Collections.sort(documentInfo.getSigners(), new Comparator<DocumentSigner>() {
 			        @Override
 			        public int compare(DocumentSigner o1, DocumentSigner o2) {
 				        int ret = 0;
 				        // Ordena per data descendent, les nules darreres i finalment per nom.
 				        if (o1 != null && o1.getDataSignatura() != null && o2 != null && o2.getDataSignatura() != null) {
 					        try {
 						        Date dataSignatura1 = sdf.parse(o1.getDataSignatura());
 						        Date dataSignatura2 = sdf.parse(o2.getDataSignatura());
 						        ret = - dataSignatura1.compareTo(dataSignatura2);
 					        } catch(Exception e) {
 						        log.error("Error comparant dates de singatures " + o1.getDataSignatura() + " i " + o2.getDataSignatura());
 						        ret = o1.getSignerCN().compareTo(o2.getSignerCN());
 					        }
 				        } else if (o1 != null && o1.getDataSignatura() != null) {
 					        ret = -1;
 				        } else if (o2 != null && o2.getDataSignatura() != null) {
 					        ret = 1;
 				        } else {
 					        // En cas de que cap tingui data ordena per nom
 					        ret = StringUtils.compare(
 							        o1 != null ? o1.getSignerCN() : null,
 							        o2 != null ? o2.getSignerCN() : null);
 				        }
 				        return ret;
 			        }
 		        });
 		    }
	        return documentInfo;
        } catch (Exception ex) {
			error = ex;
			String message = ex.getMessage();
            if (message == null || !message.contains("es.caib.signatura.error.ReservaNotFoundException")) {
            	// Els errors del servei remot (502, 503, timeout...) es repeteixen milers de vegades quan el servei
            	// falla i la traça no aporta res: una sola línia. La resta, amb la traça completa.
            	if (ErrorsEsperables.isEsperable(ex)) {
            		log.error("Error consultant el servei antic per al hash " + hash + ": " + ErrorsEsperables.resum(ex));
            	} else {
            		log.error("Error consultant el servei antic per al hash " + hash + ": " + message, ex);
            	}
            	// Ja registrat: les capes superiors no l'han de tornar a registrar amb la traça.
                throw new GenericServiceException(ex, false);
            }
        } finally {
			integracionsHelper.addOperation(IntegracioApp.CUS, t0, "Consulta de custòdia per hash", endpoint,
				IntegracionsHelper.params("hash", hash), error);
		}
        return null;
    }

    /** Llegeix la propietat pel timeout. És un text amb el valor en ms. Es llegeix a cada crida: es pot
     * canviar des del backoffice sense reiniciar.
     *
     * @return
     */
    private Integer getTimeoutPropertyValue() {
    	String timeout = configValues.get(PropertyConfig.PROP_OLD_SAVEKEEPING_TIMEOUT, "");
    	Integer timeoutValue = null;
    	if (timeout != null && !timeout.isEmpty()) {
    		try {
    			timeoutValue = Integer.valueOf(timeout);
    		} catch(Exception e) {
    			log.error("Error convertint a enter el valor pel timeout del servei antic de custodia: " + timeout);
    		}
    	}
		return timeoutValue;
	}

	@PermitAll
    public DocumentContent getDocument(String hash) throws GenericServiceException {
		long t0 = System.currentTimeMillis();
		Throwable error = null;
        try {
            Service service = new Service();
            Call call = (Call) service.createCall();
            call.setTargetEndpointAddress(new java.net.URL(this.endpoint) );
            call.setOperationName(new QName(this.endpoint, "consultarDocumentoPorHash"));
            byte[] ret = (byte[]) call.invoke( new Object[] { hash } );
            if (ret != null) {
                DocumentContent dc = new DocumentContent();
                dc.setCsv(hash);
                dc.setContent(ret);
                Tika tika = new Tika();
                String mime = tika.detect(ret);
                dc.setMimeType(mime);
                return dc;
            }
        } catch (Exception e) {
			error = e;
			throw new GenericServiceException(e);
        } finally {
			integracionsHelper.addOperation(IntegracioApp.CUS, t0, "Descàrrega del document de custòdia", endpoint,
				IntegracionsHelper.params("hash", hash), error);
		}
        return null;
    }

    private Boolean getBooleanFromNode(Node nodeValue) {
        if (nodeValue == null) {
            return false;
        } else {
            String value = nodeValue.getText();
            return value.equals("S")?true:(value.equals("N")?false: false);
        }
    }

    private String getStringFromNode(Node nodeValue) {
        if (nodeValue == null) {
            return "";
        } else {
            return nodeValue.getText();
        }
    }



}
