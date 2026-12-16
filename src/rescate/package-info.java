/**
 * Práctica 3: misión de rescate. Cuatro agentes JADE que se coordinan con mensajes FIPA ACL para
 * recoger a ocho renos y llevarlos a la cabaña de Santa.
 *
 * <p><b>Agentes</b>
 *
 * <ul>
 *   <li>{@link rescate.AgenteSanta}: busca voluntario, crea el run y comprueba la entrega.
 *   <li>{@link rescate.AgenteBuscador}: recorre el mapa.
 *   <li>{@link rescate.AgenteRudolph}: da los destinos de uno en uno.
 *   <li>{@link rescate.AgenteElfo}: traduce entre Santa y el buscador.
 * </ul>
 *
 * <p><b>Comunicación</b>
 *
 * <ul>
 *   <li>{@link rescate.Conversacion}: enviar, responder y esperar mensajes.
 *   <li>{@link rescate.Idioma}: los tres formatos de texto del guion.
 *   <li>{@code Traductor}: peticiones del buscador al elfo.
 *   <li>{@link rescate.Objetivo}: destino que Rudolph comunica al buscador.
 *   <li>{@link rescate.ErrorProtocolo}: la conversación no puede continuar.
 * </ul>
 *
 * <p><b>Conexión con DBA Lab</b>
 *
 * <ul>
 *   <li>{@link rescate.LaboratorioSanta} y {@link rescate.LaboratorioRudolph}: lo que cada agente
 *       necesita del laboratorio. Separarlo permite probar los agentes sin red.
 *   <li>{@link rescate.LaboratorioDba}: implementación real de las dos anteriores.
 *   <li>{@link rescate.EntornoBuscador} y {@code EntornoBuscadorDba}: sensores y movimientos del
 *       buscador.
 *   <li>{@link rescate.ClienteRescate}: peticiones HTTP y recuperación ante cortes de red.
 *   <li>{@link rescate.FalloMision}: DBA Lab ha rechazado una operación.
 *   <li>{@code VistaResumen}: progreso por consola cada 100 movimientos.
 * </ul>
 *
 * <p>La navegación está en {@link grid.PoliticaGridMemoria}. El protocolo se explica en {@code
 * docs/protocolo.md}.
 */
package rescate;
