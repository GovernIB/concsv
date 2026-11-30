package es.caib.concsv.logic.service;

import com.sun.net.httpserver.HttpServer;
import es.caib.comanda.ms.salut.helper.IntegracioApp;
import es.caib.concsv.logic.helper.ConfigValues;
import es.caib.concsv.logic.helper.IntegracionsHelper;
import es.caib.concsv.logic.intf.model.DocumentInfo;
import es.caib.concsv.logic.intf.model.DocumentSigner;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

/**
 * Crides reals (SOAP amb Axis) a una custòdia falsa: per descarregar l'original (#25) es fa una sola crida a la
 * custòdia i cap a @firma; la consulta completa en fa dues i valida les firmes.
 */
public class OldSaveKeepingServiceTest {

	private static final String CONSULTA = "consultarCustodiaXMLPorHash";
	private static final String DESCARREGA = "consultarDocumentoPorHash";
	private static final String HASH = "16842395784991136839.20230516021458.11740.64.20230516";

	private HttpServer custodia;
	private final Map<String, AtomicInteger> crides = new ConcurrentHashMap<>();
	private OldSaveKeepingService service;
	private IntegracionsHelper integracionsHelper;

	@Before
	public void setUp() throws Exception {
		byte[] xml = xmlCustodia().getBytes(StandardCharsets.UTF_8);
		byte[] pdf;
		try (InputStream is = getClass().getClassLoader().getResourceAsStream("blank_signed_x_3.pdf")) {
			pdf = is.readAllBytes();
		}
		custodia = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		custodia.createContext("/custodia", exchange -> {
			String peticio = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			String operacio = peticio.contains(CONSULTA) ? CONSULTA : peticio.contains(DESCARREGA) ? DESCARREGA : "?";
			crides.computeIfAbsent(operacio, k -> new AtomicInteger()).incrementAndGet();
			byte[] resposta = respostaSoap(operacio, CONSULTA.equals(operacio) ? xml : pdf);
			exchange.getResponseHeaders().add("Content-Type", "text/xml; charset=utf-8");
			exchange.sendResponseHeaders(200, resposta.length);
			exchange.getResponseBody().write(resposta);
			exchange.close();
		});
		custodia.start();

		ConfigValues configValues = Mockito.mock(ConfigValues.class);
		// La validació no arriba a @firma: falla en llegir-ne la configuració, però deixa constància de l'intent
		Mockito.when(configValues.getProperties()).thenThrow(new IllegalStateException("@firma no disponible al test"));
		integracionsHelper = Mockito.mock(IntegracionsHelper.class);
		service = new OldSaveKeepingService();
		camp("endpoint", "http://localhost:" + custodia.getAddress().getPort() + "/custodia");
		camp("queryUrl", "https://csv.example/view/");
		camp("integracionsHelper", integracionsHelper);
		camp("configValues", configValues);
	}

	@After
	public void tearDown() {
		custodia.stop(0);
	}

	@Test
	public void perALOriginalNomesConsultaLaCustodiaINoValidaLesFirmes() throws Exception {
		DocumentInfo info = service.checkHash(HASH, false);

		assertEquals(1, crides(CONSULTA));
		assertEquals(0, crides(DESCARREGA));
		Mockito.verify(integracionsHelper, Mockito.never())
			.addOperation(eq(IntegracioApp.VFI), anyLong(), anyString(), any(), any(), any());
		assertEquals(Boolean.TRUE, info.getSenseValidacioFirmes());
		assertEquals(Boolean.TRUE, info.getCorrectSafeKeeping());
		assertEquals("document.pdf", info.getDocumentName());
		assertEquals("https://csv.example/view/" + HASH, info.getDownloadUrl());
		// Els signants del XML de custòdia, sense el DNI
		List<DocumentSigner> signants = info.getSigners();
		assertEquals(1, signants.size());
		assertEquals("NOM SIGNANT", signants.get(0).getSignerCN());
	}

	@Test
	public void laConsultaCompletaDescarregaElPdfIValidaLesFirmes() throws Exception {
		DocumentInfo info = service.checkHash(HASH);

		assertEquals(1, crides(CONSULTA));
		assertEquals(1, crides(DESCARREGA));
		Mockito.verify(integracionsHelper)
			.addOperation(eq(IntegracioApp.VFI), anyLong(), anyString(), any(), any(), any());
		assertNull(info.getSenseValidacioFirmes());
		assertTrue(info.getSigners().stream().anyMatch(s -> DocumentSigner.CERTIFICATE_ERROR.equals(s.getSignerCN())));
	}

	private int crides(String operacio) {
		AtomicInteger n = crides.get(operacio);
		return n != null ? n.get() : 0;
	}

	private void camp(String nom, Object valor) throws Exception {
		Field field = OldSaveKeepingService.class.getDeclaredField(nom);
		field.setAccessible(true);
		field.set(service, valor);
	}

	private static String xmlCustodia() {
		return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
			+ "<vcd:ViewCustodiaData xmlns:vcd=\"urn:concsv:test\">"
			+ "<vcd:CustodiaOK>S</vcd:CustodiaOK>"
			+ "<vcd:JerarquiaValida>S</vcd:JerarquiaValida>"
			+ "<vcd:JerarquiaVerificada>S</vcd:JerarquiaVerificada>"
			+ "<vcd:Documento><vcd:CodigoExterno>11740</vcd:CodigoExterno><vcd:Nombre>document.pdf</vcd:Nombre>"
			+ "<vcd:Clase>BOIB</vcd:Clase></vcd:Documento>"
			+ "<vcd:Firmantes><vcd:Firmante><vcd:FirmanteCN>NOM SIGNANT - 12345678Z</vcd:FirmanteCN></vcd:Firmante></vcd:Firmantes>"
			+ "<vcd:Sellos><vcd:Sello><vcd:TipoSello>CUSTODIA</vcd:TipoSello><vcd:FechaSello>16/05/2023 02:14</vcd:FechaSello></vcd:Sello></vcd:Sellos>"
			+ "</vcd:ViewCustodiaData>";
	}

	private static byte[] respostaSoap(String operacio, byte[] contingut) {
		return ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
			+ "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\""
			+ " xmlns:xsd=\"http://www.w3.org/2001/XMLSchema\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">"
			+ "<soapenv:Body>"
			+ "<ns1:" + operacio + "Response soapenv:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\" xmlns:ns1=\"urn:custodia\">"
			+ "<" + operacio + "Return xsi:type=\"xsd:base64Binary\">" + Base64.getEncoder().encodeToString(contingut) + "</" + operacio + "Return>"
			+ "</ns1:" + operacio + "Response>"
			+ "</soapenv:Body></soapenv:Envelope>").getBytes(StandardCharsets.UTF_8);
	}

}
