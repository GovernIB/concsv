package es.caib.concsv.logic.helper;

import es.caib.concsv.logic.intf.config.PropertyConfig;
import es.caib.concsv.logic.intf.model.DocumentContent;
import es.caib.concsv.logic.intf.model.DocumentInfo;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import javax.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import javax.inject.Inject;

/**
 * Implementació d'una cache basada en sistema de fitxers.
 *
 * <p>Aquesta classe permet emmagatzemar i recuperar dades binàries
 * utilitzant el sistema de fitxers local com a persistència.</p>
 *
 * <p>Característiques principals:</p>
 * <ul>
 *   <li>Cache basada en disc (filesystem)</li>
 *   <li>Separació per tipus de recurs ({@link CacheType})</li>
 *   <li>Expiració automàtica basada en TTL configurat en hores</li>
 *   <li>Sliding expiration (renovació del TTL en cada accés)</li>
 *   <li>Neteja de fitxers expirats i dels més antics quan se supera la mida total màxima</li>
 *   <li>Mida màxima per document (un document més gran no es desa)</li>
 * </ul>
 *
 * <p>El TTL es defineix en hores i es basa en el {@code lastModifiedTime}
 * dels fitxers per determinar si han expirat.</p>
 *
 * @author Limit Tecnologies
 */
@Slf4j
@ApplicationScoped
public class CacheHelper {

	/**
	 * Valors fixats pels tests. Si són null es llegeixen de la configuració a cada ús (es poden
	 * canviar des del backoffice sense reiniciar), veure {@link #getFitxersPath()} i
	 * {@link #getCacheTtlMinuts()}.
	 */
	private String fitxersPath;
	private Long cacheTtlMinuts;
	private Long cacheMidaMaximaMb;
	private Long cacheMidaDocumentMaximaMb;

	/** Mida màxima total de la cache en MB per defecte (propietat {@code cache.mida.maxima.mb}). */
	static final long MIDA_MAXIMA_MB_PER_DEFECTE = 1024L;
	/** Mida màxima d'un document a la cache en MB per defecte (propietat {@code cache.mida.document.maxima.mb}). */
	static final long MIDA_DOCUMENT_MAXIMA_MB_PER_DEFECTE = 50L;
	private static final long BYTES_PER_MB = 1024L * 1024L;

	@Inject
	private ConfigValues configValues;

	/**
	 * Recupera la informació d'un document de la cache.
	 * <p>Mai propaga errors: si l'entrada no es pot llegir (fitxer corrupte, o
	 * {@link java.io.InvalidClassException} perquè la classe {@link DocumentInfo} ha canviat des que
	 * es va desar) s'elimina el fitxer i es retorna {@link Optional#empty()}, de manera que el
	 * consultor torni a obtenir el document de l'origen i el pugui tornar a desar a la cache.
	 * @param id identificador lògic del recurs cachejat (CSV o UUID)
	 * @param isUuid indica si l'identificador és un UUID
	 * @return la informació del document o empty si no existeix / ha expirat / no s'ha pogut llegir
	 */
	public Optional<DocumentInfo> getInfo(String id, boolean isUuid) {
		return get(resolveInfoPath(id, isUuid), DocumentInfo.class);
	}

	public void setInfo(String id, boolean isUuid, DocumentInfo documentInfo) throws IOException {
		set(resolveInfoPath(id, isUuid), documentInfo);
	}

	/**
	 * Recupera el contingut d'un document de la cache.
	 * <p>Comportament:
	 * <ul>
	 *   <li>Retorna {@link Optional#empty()} si el fitxer no existeix</li>
	 *   <li>Elimina i retorna empty si el contingut ha expirat</li>
	 *   <li>Elimina i retorna empty si el contingut no es pot llegir o deserialitzar</li>
	 *   <li>Si és vàlid, renova el TTL (sliding expiration)</li>
	 * </ul>
	 * @param id identificador lògic del recurs cachejat
	 * @param type tipus de cache
	 * @param lang idioma del document
	 * @return el contingut del document o empty si no existeix / ha expirat / no s'ha pogut llegir
	 */
	public Optional<DocumentContent> getContent(String id, CacheType type, String lang) {
		return get(resolveContentPath(id, type, lang), DocumentContent.class);
	}

	/**
	 * Desa o sobrescriu el contingut d'un document a la cache.
	 * <p>Si el fitxer ja existeix, es substitueix completament.
	 * @param id identificador lògic del recurs
	 * @param type tipus de cache
	 * @param lang idioma del document
	 * @param documentContent dades del document a emmagatzemar
	 * @throws IOException si hi ha errors escrivint al sistema de fitxers
	 */
	public void setContent(String id, CacheType type, String lang, DocumentContent documentContent) throws IOException {
		// Un document per sobre del límit per document no es desa: es serveix igualment, però sense cache.
		long midaMaximaDocument = getCacheMidaDocumentMaximaBytes();
		byte[] contingut = documentContent != null ? documentContent.getContent() : null;
		if (midaMaximaDocument > 0 && contingut != null && contingut.length > midaMaximaDocument) {
			log.info("El document \"{}\" ({} bytes) supera la mida màxima per document de la memòria cau ({} bytes): no es desa.",
				id, contingut.length, midaMaximaDocument);
			return;
		}
		Path file = resolveContentPath(id, type, lang);
		Files.createDirectories(file.getParent());
		try (ObjectOutputStream oos = new ObjectOutputStream(Files.newOutputStream(file))) {
			oos.writeObject(documentContent);
		}
	}

	/**
	 * Neteja la cache: elimina els fitxers expirats i, si el total supera la mida màxima, els més antics.
	 * <p>Recorr recursivament la carpeta de cache una sola vegada (mida i data de cada fitxer venen
	 * dels atributs del recorregut, sense accessos addicionals al disc) i:</p>
	 * <ol>
	 *   <li>Si hi ha TTL, elimina els fitxers que l'han superat.</li>
	 *   <li>Si hi ha mida màxima total i els fitxers restants la superen (independentment del TTL),
	 *   elimina els més antics (darrera modificació, que en llegir es renova: el que fa més temps que
	 *   no es consulta) tants com calgui fins quedar per sota del límit.</li>
	 * </ol>
	 * @return nombre de fitxers eliminats (expirats més eliminats per mida)
	 * @throws IOException si hi ha errors accedint al sistema de fitxers
	 */
	public int cleanExpired() throws IOException {
		// Els límits es llegeixen un sol cop: abans el TTL es llegia dues vegades per fitxer i, amb
		// milers de fitxers, la neteja no acabava dins el minut (WFLYEJB0043).
		long ttlMinuts = getCacheTtlMinuts();
		long midaMaxima = getCacheMidaMaximaBytes();
		if (ttlMinuts <= 0 && midaMaxima <= 0) {
			return 0;
		}
		Path root = resolveCacheRoot();
		if (!Files.exists(root)) {
			return 0;
		}
		List<FitxerCache> fitxers = new ArrayList<>();
		Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
				if (attrs.isRegularFile()) {
					fitxers.add(new FitxerCache(file, attrs.size(), attrs.lastModifiedTime().toMillis()));
				}
				return FileVisitResult.CONTINUE;
			}
			@Override
			public FileVisitResult visitFileFailed(Path file, IOException ex) {
				// Un fitxer que desapareix durant el recorregut no ha d'aturar la neteja
				return FileVisitResult.CONTINUE;
			}
		});
		long total = 0;
		for (FitxerCache fitxer: fitxers) {
			total += fitxer.mida;
		}
		int removed = 0;
		List<FitxerCache> restants = new ArrayList<>();
		for (FitxerCache fitxer: fitxers) {
			if (ttlMinuts > 0 && isExpired(fitxer.modificat, ttlMinuts) && deleteQuietly(fitxer.path)) {
				total -= fitxer.mida;
				removed++;
			} else {
				restants.add(fitxer);
			}
		}
		if (midaMaxima > 0 && total > midaMaxima) {
			long totalAbans = total;
			int removedPerMida = 0;
			restants.sort(Comparator.comparingLong(fitxer -> fitxer.modificat));
			for (FitxerCache fitxer: restants) {
				if (total <= midaMaxima) {
					break;
				}
				if (deleteQuietly(fitxer.path)) {
					total -= fitxer.mida;
					removedPerMida++;
				}
			}
			removed += removedPerMida;
			log.info("La memòria cau superava la mida màxima ({} bytes): s'han eliminat {} fitxers antics, de {} a {} bytes.",
				midaMaxima, removedPerMida, totalAbans, total);
		}
		return removed;
	}

	/** Fitxer de la cache amb les dades que necessita la neteja. */
	private static class FitxerCache {
		private final Path path;
		private final long mida;
		private final long modificat;

		FitxerCache(Path path, long mida, long modificat) {
			this.path = path;
			this.mida = mida;
			this.modificat = modificat;
		}
	}

	/**
	 * Llegeix una entrada de la cache.
	 * <p>La cache és només una optimització, així que cap error de lectura no s'ha de propagar
	 * al consultor: si l'entrada no es pot recuperar (fitxer corrupte o truncat, error d'accés al
	 * sistema de fitxers, o {@link java.io.InvalidClassException} perquè la classe desada ja no és
	 * compatible amb la classe local després d'un desplegament) s'elimina el fitxer i es retorna
	 * {@link Optional#empty()}, de manera que el document es torni a obtenir de l'origen i es
	 * pugui tornar a desar a la cache en el seu lloc.
	 * @param file fitxer de la cache a llegir
	 * @param type classe esperada de l'objecte cachejat
	 * @return l'objecte cachejat o empty si no existeix / ha expirat / no s'ha pogut llegir
	 */
	private <T extends Serializable> Optional<T> get(Path file, Class<T> type) {
		try {
			if (!Files.exists(file)) {
				return Optional.empty();
			}
			if (isExpired(Files.getLastModifiedTime(file).toMillis(), getCacheTtlMinuts())) {
				Files.deleteIfExists(file);
				return Optional.empty();
			}
			Files.setLastModifiedTime(
				file,
				FileTime.from(Instant.now()));
			try (ObjectInputStream ois = new ObjectInputStream(Files.newInputStream(file))) {
				// ofNullable perquè a la cache s'hi poden haver desat entrades nul·les
				// (consultes que no han trobat el document)
				return Optional.ofNullable(type.cast(ois.readObject()));
			}
		} catch (Exception ex) {
			log.warn(
				"No s'ha pogut recuperar l'entrada de cache \"{}\": {}. S'elimina el fitxer i es tornarà a consultar a l'origen.",
				file,
				ex.toString());
			deleteQuietly(file);
			return Optional.empty();
		}
	}

	/**
	 * Elimina un fitxer de la cache sense propagar els errors.
	 * @return {@code true} si el fitxer ja no hi és (l'ha eliminat o ja no existia), {@code false} si no s'ha pogut eliminar
	 */
	private boolean deleteQuietly(Path file) {
		try {
			Files.deleteIfExists(file);
			return true;
		} catch (Exception ex) {
			log.warn("No s'ha pogut eliminar el fitxer de cache \"{}\": {}", file, ex.toString());
			return false;
		}
	}

	private <T extends Serializable> void set(Path file, T object) throws IOException {
		Files.createDirectories(file.getParent());
		try (ObjectOutputStream oos = new ObjectOutputStream(Files.newOutputStream(file))) {
			oos.writeObject(object);
		}
	}

	private Path resolveInfoPath(String id, boolean isUuid) {
		String safeId = id.replaceAll("[^a-zA-Z0-9._-]", "_");
		return resolveCacheRoot().
			resolve("INFO").
			resolve((isUuid ? "UUID_" : "CSV_") + safeId);
	}

	private Path resolveContentPath(String id, CacheType type, String lang) {
		String safeId = id.replaceAll("[^a-zA-Z0-9._-]", "_");
		String safeIdWithLang = lang != null ? safeId + "_" + lang : safeId;
		return resolveCacheRoot().
			resolve(type.name()).
			resolve(safeIdWithLang);
	}

	private Path resolveCacheRoot() {
		return Paths.get(getFitxersPath(), "cache");
	}

	/** Carpeta de fitxers de l'aplicació (propietat {@code fitxers}, obligatòria). */
	private String getFitxersPath() {
		String path = fitxersPath != null ? fitxersPath : configValues.get(PropertyConfig.PROP_FITXERS_PATH);
		if (path == null) {
			throw new IllegalStateException("Falta la propietat " + PropertyConfig.PROP_FITXERS_PATH);
		}
		return path;
	}

	/** Minuts de vida d'un document a la memòria cau (propietat {@code cache.ttl.minuts}, 30 per defecte). */
	private long getCacheTtlMinuts() {
		return cacheTtlMinuts != null ? cacheTtlMinuts : configValues.getLong(PropertyConfig.PROP_CACHE_TTL_MINUTS, 30L);
	}

	/** Mida màxima total de la cache en bytes (propietat {@code cache.mida.maxima.mb}, 1024 MB per defecte); 0 = sense límit. */
	private long getCacheMidaMaximaBytes() {
		long mb = cacheMidaMaximaMb != null ? cacheMidaMaximaMb :
			configValues.getLong(PropertyConfig.PROP_CACHE_MIDA_MAXIMA_MB, MIDA_MAXIMA_MB_PER_DEFECTE);
		return mb > 0 ? mb * BYTES_PER_MB : 0;
	}

	/** Mida màxima d'un document a la cache en bytes (propietat {@code cache.mida.document.maxima.mb}, 50 MB per defecte); 0 = sense límit. */
	private long getCacheMidaDocumentMaximaBytes() {
		long mb = cacheMidaDocumentMaximaMb != null ? cacheMidaDocumentMaximaMb :
			configValues.getLong(PropertyConfig.PROP_CACHE_MIDA_DOCUMENT_MAXIMA_MB, MIDA_DOCUMENT_MAXIMA_MB_PER_DEFECTE);
		return mb > 0 ? mb * BYTES_PER_MB : 0;
	}

	private static boolean isExpired(long timestamp, long ttlMinuts) {
		if (ttlMinuts == 0) return false;
		return (System.currentTimeMillis() - timestamp) > Duration.ofMinutes(ttlMinuts).toMillis();
	}

	public enum CacheType {
		ORIGINAL,
		IMPRIMIBLE
	}

	/** Mètodes per fer tests */

	void setConfigValues(ConfigValues configValues) {
		this.configValues = configValues;
	}

	public void setFitxersPath(String fitxersPath) {
		this.fitxersPath = fitxersPath;
	}

	public void setCacheTtlMinuts(long cacheTtlMinuts) {
		this.cacheTtlMinuts = cacheTtlMinuts;
	}

	public void setCacheMidaMaximaMb(long cacheMidaMaximaMb) {
		this.cacheMidaMaximaMb = cacheMidaMaximaMb;
	}

	public void setCacheMidaDocumentMaximaMb(long cacheMidaDocumentMaximaMb) {
		this.cacheMidaDocumentMaximaMb = cacheMidaDocumentMaximaMb;
	}

	@Getter
	@AllArgsConstructor
	private static class ExceptionInfo implements Serializable {
		private Class<? extends Throwable> exceptionType;
		private String exceptionMessage;
		private Throwable cause;
	}

}
