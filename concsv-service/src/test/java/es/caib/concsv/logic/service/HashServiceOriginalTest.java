package es.caib.concsv.logic.service;

import es.caib.concsv.logic.helper.CacheHelper;
import es.caib.concsv.logic.helper.ConfigValues;
import es.caib.concsv.logic.helper.DocumentsExclososHelper;
import es.caib.concsv.logic.helper.SubsistemesHelper;
import es.caib.concsv.logic.intf.config.PropertyConfig;
import es.caib.concsv.logic.intf.enums.DocumentLocation;
import es.caib.concsv.logic.intf.model.DocumentInfo;
import es.caib.concsv.logic.intf.service.NewDigitalArchiveServiceInterface;
import es.caib.concsv.logic.intf.service.OldSaveKeepingServiceInterface;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

/**
 * Descàrrega de l'original d'un document de la custòdia antiga sense validar-ne les firmes a @firma (#25), i
 * convivència a la memòria cau amb la informació completa que necessiten la consulta i la còpia imprimible.
 */
public class HashServiceOriginalTest {

	private static final String CSV = "csv-custodia";

	private HashService hashService;
	private ConfigValues configValues;
	private CacheHelper cacheHelper;
	private OldSaveKeepingServiceInterface oldSaveKeepingService;
	private NewDigitalArchiveServiceInterface newDigitalArchiveService;

	@Before
	public void setUp() throws Exception {
		configValues = Mockito.mock(ConfigValues.class);
		Mockito.when(configValues.getBoolean(PropertyConfig.PROP_CONSULT_NEW_DIGITAL_ARCHIVE, false)).thenReturn(true);
		Mockito.when(configValues.getBoolean(PropertyConfig.PROP_CONSULT_OLD_SAFEKEEPING, false)).thenReturn(true);
		cacheHelper = Mockito.mock(CacheHelper.class);
		Mockito.when(cacheHelper.getInfo(anyString(), anyBoolean())).thenReturn(Optional.empty());
		oldSaveKeepingService = Mockito.mock(OldSaveKeepingServiceInterface.class);
		Mockito.when(oldSaveKeepingService.checkHash(CSV, false)).thenAnswer(i -> custodia(true));
		Mockito.when(oldSaveKeepingService.checkHash(CSV, true)).thenAnswer(i -> custodia(false));
		// No és a l'Arxiu: retorna null
		newDigitalArchiveService = Mockito.mock(NewDigitalArchiveServiceInterface.class);

		hashService = new HashService();
		hashService.setConfigValues(configValues);
		hashService.setCacheHelper(cacheHelper);
		hashService.setOldSaveKeepingService(oldSaveKeepingService);
		hashService.setNewDigitalArchiveService(newDigitalArchiveService);
		hashService.setSubsistemesHelper(Mockito.mock(SubsistemesHelper.class));
		hashService.setDocumentsExclososHelper(Mockito.mock(DocumentsExclososHelper.class));
	}

	@Test
	public void lOriginalNoValidaLesFirmesALaCustodiaAntiga() throws Exception {
		DocumentInfo info = hashService.checkHashOriginal(CSV);

		assertEquals(Boolean.TRUE, info.getSenseValidacioFirmes());
		Mockito.verify(oldSaveKeepingService).checkHash(CSV, false);
		Mockito.verify(oldSaveKeepingService, Mockito.never()).checkHash(anyString(), eq(true));
		Mockito.verify(oldSaveKeepingService, Mockito.never()).checkHash(anyString());
	}

	@Test
	public void laConsultaValidaLesFirmes() throws Exception {
		DocumentInfo info = hashService.checkHash(CSV);

		assertNull(info.getSenseValidacioFirmes());
		Mockito.verify(oldSaveKeepingService).checkHash(CSV, true);
		Mockito.verify(oldSaveKeepingService, Mockito.never()).checkHash(anyString(), eq(false));
	}

	/** Així les descàrregues repetides de l'original no tornen a consultar la custòdia. */
	@Test
	public void laInformacioSenseFirmesEsDesaALaMemoriaCau() throws Exception {
		cacheActiva();

		hashService.checkHashOriginal(CSV);

		ArgumentCaptor<DocumentInfo> desada = ArgumentCaptor.forClass(DocumentInfo.class);
		Mockito.verify(cacheHelper).setInfo(eq(CSV), eq(false), desada.capture());
		assertEquals(Boolean.TRUE, desada.getValue().getSenseValidacioFirmes());
	}

	/** La consulta del front i la còpia imprimible necessiten els signants validats i les dades del PDF. */
	@Test
	public void laConsultaNoFaServirLaInformacioSenseFirmesDeLaMemoriaCau() throws Exception {
		cacheActiva();
		Mockito.when(cacheHelper.getInfo(CSV, false)).thenReturn(Optional.of(custodia(true)));

		DocumentInfo info = hashService.checkHash(CSV);

		assertNull(info.getSenseValidacioFirmes());
		Mockito.verify(oldSaveKeepingService).checkHash(CSV, true);
		// I la substitueix per la completa
		ArgumentCaptor<DocumentInfo> desada = ArgumentCaptor.forClass(DocumentInfo.class);
		Mockito.verify(cacheHelper).setInfo(eq(CSV), eq(false), desada.capture());
		assertNull(desada.getValue().getSenseValidacioFirmes());
	}

	@Test
	public void lOriginalFaServirLaInformacioSenseFirmesDeLaMemoriaCau() throws Exception {
		cacheActiva();
		DocumentInfo aLaCau = custodia(true);
		Mockito.when(cacheHelper.getInfo(CSV, false)).thenReturn(Optional.of(aLaCau));

		assertSame(aLaCau, hashService.checkHashOriginal(CSV));
		Mockito.verifyNoInteractions(oldSaveKeepingService, newDigitalArchiveService);
	}

	@Test
	public void lOriginalFaServirLaInformacioCompletaDeLaMemoriaCau() throws Exception {
		cacheActiva();
		DocumentInfo aLaCau = custodia(false);
		Mockito.when(cacheHelper.getInfo(CSV, false)).thenReturn(Optional.of(aLaCau));

		assertSame(aLaCau, hashService.checkHashOriginal(CSV));
		Mockito.verifyNoInteractions(oldSaveKeepingService, newDigitalArchiveService);
	}

	/** Els documents de l'Arxiu no canvien: no arriben a la custòdia antiga. */
	@Test
	public void lOriginalDUnDocumentDeLArxiuNoConsultaLaCustodia() throws Exception {
		DocumentInfo arxiu = new DocumentInfo();
		arxiu.setDocumentLocation(DocumentLocation.NewDigitalArchive);
		arxiu.setHash(CSV);
		arxiu.setDocumentCode("uuid");
		arxiu.setExtensionFormato("pdf");
		Mockito.when(newDigitalArchiveService.checkHash(CSV)).thenReturn(arxiu);

		assertSame(arxiu, hashService.checkHashOriginal(CSV));
		Mockito.verifyNoInteractions(oldSaveKeepingService);
	}

	private void cacheActiva() {
		Mockito.when(configValues.getBoolean(PropertyConfig.PROP_CACHE_ACTIVA, false)).thenReturn(true);
	}

	/** Informació d'un document de la custòdia antiga, com la retorna {@code OldSaveKeepingService}. */
	private static DocumentInfo custodia(boolean senseValidacioFirmes) {
		DocumentInfo info = new DocumentInfo();
		info.setDocumentLocation(DocumentLocation.OldSaveKeeping);
		info.setCorrectSafeKeeping(true);
		info.setHash(CSV);
		info.setDocumentName("document.pdf");
		info.setExtensionFormato("pdf");
		info.setSigners(new ArrayList<>());
		if (senseValidacioFirmes) {
			info.setSenseValidacioFirmes(true);
		}
		return info;
	}

}
