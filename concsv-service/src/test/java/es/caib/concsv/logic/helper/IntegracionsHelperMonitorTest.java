package es.caib.concsv.logic.helper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.net.ConnectException;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import es.caib.comanda.model.server.monitoring.IntegracioSalut;
import es.caib.comanda.ms.salut.helper.IntegracioApp;
import es.caib.concsv.logic.helper.MonitorIntegracioHelper.Registre;
import es.caib.concsv.logic.intf.exception.DocumentNotExistException;
import es.caib.concsv.logic.intf.model.IntegracioAccioEstatEnum;
import es.caib.concsv.logic.intf.model.IntegracioAccioTipusEnum;
import es.caib.concsv.logic.intf.model.IntegracioCodiEnum;

/**
 * Tests del pas de les peticions a les integracions cap al monitor d'integracions del backoffice.
 */
public class IntegracionsHelperMonitorTest {

	private IntegracionsHelper helper;
	private MonitorIntegracioHelper monitor;

	@Before
	public void setUp() {
		helper = new IntegracionsHelper();
		helper.init();
		monitor = mock(MonitorIntegracioHelper.class);
		helper.setMonitorIntegracioHelper(monitor);
	}

	private Registre registreEncuat() {
		ArgumentCaptor<Registre> captor = ArgumentCaptor.forClass(Registre.class);
		verify(monitor).encua(captor.capture());
		return captor.getValue();
	}

	@Test
	public void senseExcepcioEsRegistraComCorrecta() {
		Map<String, String> params = IntegracionsHelper.params("uuid", "abc");

		helper.addOperation(IntegracioApp.ARX, System.currentTimeMillis() - 5, "Consulta", "http://arxiu", params, null);

		Registre registre = registreEncuat();
		assertEquals(IntegracioCodiEnum.ARXIU, registre.getCodi());
		assertEquals(IntegracioAccioEstatEnum.OK, registre.getEstat());
		assertEquals(IntegracioAccioTipusEnum.ENVIAMENT, registre.getTipus());
		assertEquals("Consulta", registre.getDescripcio());
		assertEquals("http://arxiu", registre.getEndpoint());
		assertEquals(params, registre.getParametres());
		assertTrue(registre.getTempsResposta() >= 5);
		assertNull(registre.getExcepcioMessage());
		assertNull(registre.getExcepcioStacktrace());
		assertNull(registre.getErrorDescripcio());
	}

	@Test
	public void ambExcepcioEsRegistraComErrorAmbLaTraca() {
		helper.addOperation(IntegracioApp.CUS, System.currentTimeMillis(), "Consulta de custodia", null,
				IntegracionsHelper.params("hash", "h1"), new ConnectException("Connection refused"));

		Registre registre = registreEncuat();
		assertEquals(IntegracioCodiEnum.CUSTODIA, registre.getCodi());
		assertEquals(IntegracioAccioEstatEnum.ERROR, registre.getEstat());
		assertEquals("Error en: Consulta de custodia", registre.getErrorDescripcio());
		assertTrue(registre.getExcepcioMessage().startsWith("ConnectException"));
		assertNotNull(registre.getExcepcioStacktrace());
		assertTrue(registre.getExcepcioStacktrace().contains("ConnectException"));
	}

	@Test
	public void documentNoTrobatEsRegistraComWarningSenseTraca() {
		Map<String, String> params = IntegracionsHelper.params("csv", "abc123");

		helper.addOperation(IntegracioApp.ARX, System.currentTimeMillis() - 5, "Cerca de document per CSV",
				"http://arxiu", params, new DocumentNotExistException("csv:abc123"));

		Registre registre = registreEncuat();
		assertEquals(IntegracioCodiEnum.ARXIU, registre.getCodi());
		assertEquals(IntegracioAccioEstatEnum.WARNING, registre.getEstat());
		assertEquals(IntegracioAccioTipusEnum.ENVIAMENT, registre.getTipus());
		assertEquals("Cerca de document per CSV", registre.getDescripcio());
		assertEquals("http://arxiu", registre.getEndpoint());
		// L'identificador del document que no s'ha trobat es conserva als parametres
		assertEquals(params, registre.getParametres());
		assertTrue(registre.getTempsResposta() >= 5);
		assertEquals("Document no trobat", registre.getErrorDescripcio());
		// Ni missatge d'excepcio ni traca
		assertNull(registre.getExcepcioMessage());
		assertNull(registre.getExcepcioStacktrace());
	}

	@Test
	public void documentNoTrobatALaCustodiaAntigaEsWarning() {
		Exception axisFault = new RuntimeException("AxisFault: No se encuentra la reserva con hash h1; nested exception is: "
				+ "es.caib.signatura.error.ReservaNotFoundException: No se encuentra la reserva con hash h1");

		helper.addOperation(IntegracioApp.CUS, System.currentTimeMillis(), "Consulta de custodia per hash", null,
				IntegracionsHelper.params("hash", "h1"), axisFault);

		Registre registre = registreEncuat();
		assertEquals(IntegracioCodiEnum.CUSTODIA, registre.getCodi());
		assertEquals(IntegracioAccioEstatEnum.WARNING, registre.getEstat());
		assertEquals("h1", registre.getParametres().get("hash"));
		assertNull(registre.getExcepcioMessage());
		assertNull(registre.getExcepcioStacktrace());
	}

	@Test
	public void nomesElsDocumentsNoTrobatsSonWarning() {
		assertTrue(IntegracionsHelper.esDocumentNoTrobat(new DocumentNotExistException()));
		assertTrue(IntegracionsHelper.esDocumentNoTrobat(
				new RuntimeException("x es.caib.signatura.error.ReservaNotFoundException x")));
		// El nom curt sol no n'hi ha prou: es busca el nom complet, com fa OldSaveKeepingService
		assertFalse(IntegracionsHelper.esDocumentNoTrobat(new RuntimeException("x ReservaNotFoundException x")));
		assertFalse(IntegracionsHelper.esDocumentNoTrobat(new ConnectException("Connection refused")));
		assertFalse(IntegracionsHelper.esDocumentNoTrobat(new RuntimeException()));
		assertFalse(IntegracionsHelper.esDocumentNoTrobat(null));
	}

	@Test
	public void unDocumentNoTrobatNoComptaComErrorAComanda() {
		for (int i = 0; i < 5; i++) {
			helper.addOperation(IntegracioApp.ARX, System.currentTimeMillis(), "Cerca", null, null,
					new DocumentNotExistException("csv:" + i));
		}

		IntegracioSalut salut = salutDe(IntegracioApp.ARX);
		assertEquals(Long.valueOf(5), salut.getPeticions().getTotalOk());
		assertEquals(Long.valueOf(0), salut.getPeticions().getTotalError());
		assertEquals(Long.valueOf(0), salut.getPeticions().getPeticionsErrorUltimPeriode());
	}

	@Test
	public void unErrorRealSiQueComptaComErrorAComanda() {
		helper.addOperation(IntegracioApp.ARX, System.currentTimeMillis(), "Cerca", null, null,
				new ConnectException("Connection refused"));

		IntegracioSalut salut = salutDe(IntegracioApp.ARX);
		assertEquals(Long.valueOf(0), salut.getPeticions().getTotalOk());
		assertEquals(Long.valueOf(1), salut.getPeticions().getTotalError());
	}

	private IntegracioSalut salutDe(IntegracioApp app) {
		for (IntegracioSalut salut : helper.checkIntegracions()) {
			if (app.getCodi().equals(salut.getCodi())) {
				return salut;
			}
		}
		throw new AssertionError("No hi ha salut per a la integracio " + app.getCodi());
	}

	@Test
	public void cadaIntegracioTeElSeuCodiDelMonitor() {
		assertEquals(IntegracioCodiEnum.ARXIU, IntegracionsHelper.codiMonitor(IntegracioApp.ARX));
		assertEquals(IntegracioCodiEnum.CUSTODIA, IntegracionsHelper.codiMonitor(IntegracioApp.CUS));
		assertEquals(IntegracioCodiEnum.VALIDACIO_FIRMES, IntegracionsHelper.codiMonitor(IntegracioApp.VFI));
		assertEquals(IntegracioCodiEnum.CONVERSIO, IntegracionsHelper.codiMonitor(IntegracioApp.CDO));
		assertNull(IntegracionsHelper.codiMonitor(IntegracioApp.DIS));
	}

	@Test
	public void unaIntegracioQueNoEsMostraAlMonitorNoEsDesa() {
		helper.addOperation(IntegracioApp.DIS, System.currentTimeMillis(), "x", null, null, null);

		verify(monitor, never()).encua(any());
	}

	@Test
	public void unaFalladaDelMonitorNoArribaAQuiHaFetLaCrida() {
		doThrow(new IllegalStateException("cua trencada")).when(monitor).encua(any());

		helper.addOperation(IntegracioApp.VFI, System.currentTimeMillis(), "Validacio", null, null, null);
	}

	@Test
	public void senseMonitorInjectatSegueixFuncionant() {
		IntegracionsHelper senseMonitor = new IntegracionsHelper();
		senseMonitor.init();

		senseMonitor.addOperation(IntegracioApp.ARX, System.currentTimeMillis(), "x", null, null, null);
		senseMonitor.addOperation(IntegracioApp.ARX, System.currentTimeMillis(), "x", null, null, new RuntimeException());
	}

	@Test
	public void elsParametresNullsEsDescarten() {
		Map<String, String> params = IntegracionsHelper.params("uuid", "u1", "csv", null, null, "x");

		assertEquals(1, params.size());
		assertEquals("u1", params.get("uuid"));
	}

}
