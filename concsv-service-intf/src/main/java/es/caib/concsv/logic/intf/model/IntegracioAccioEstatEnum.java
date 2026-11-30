package es.caib.concsv.logic.intf.model;

/**
 * Resultat d'una petició a una integració externa.
 * <ul>
 * <li>{@link #OK}: la integració ha respost amb les dades demanades.</li>
 * <li>{@link #WARNING}: la integració ha respost correctament però no ha trobat el document.
 * No és un problema de la integració, així que no compta com a error (ni al monitor ni a Comanda).</li>
 * <li>{@link #ERROR}: la petició ha fallat (connexió, resposta no vàlida...).</li>
 * </ul>
 *
 * @author Límit Tecnologies
 */
public enum IntegracioAccioEstatEnum {
	OK,
	WARNING,
	ERROR
}
