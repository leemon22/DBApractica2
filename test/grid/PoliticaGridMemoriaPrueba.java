package grid;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Pruebas locales de {@link PoliticaGridMemoria} y {@link MapaConocido} con mapas pequeños y
 * bumpers simulados, sin DBA Lab.
 */
public final class PoliticaGridMemoriaPrueba {

    public static void main(String[] args) {
        probarMapaConocido();
        probarRecorridos();
        probarMemoriaEntreDestinos();
        probarEnergia();
        probarSinRuta();
        System.out.println("Pruebas de PoliticaGridMemoria y MapaConocido superadas.");
    }

    private static void probarMapaConocido() {
        MapaConocido mapa = new MapaConocido();
        Posicion p = new Posicion(0, 3);
        exigir(mapa.bumpersConocidos(p).isEmpty(), "Celda sin percibir");
        List<Long> nuevas = mapa.registrar(p, EnumSet.of(Direccion.OESTE, Direccion.SUR));
        exigir(nuevas.size() == 2, "Dos bloqueos nuevos");
        exigir(mapa.registrar(p, EnumSet.of(Direccion.OESTE)).isEmpty(), "Bloqueo ya conocido");
        exigir(mapa.bloqueada(0, 4), "Sur bloqueado");
        exigir(!mapa.bloqueada(1, 3), "Este libre");
        exigir(mapa.bloqueada(-1, 0), "Coordenadas negativas fuera del mapa");
        exigir(mapa.bumpersConocidos(p).orElseThrow()
                .equals(EnumSet.of(Direccion.OESTE, Direccion.SUR)), "Bumpers recordados");
        mapa.olvidar();
        exigir(!mapa.visitada(p) && mapa.celdasBloqueadas() == 0, "Olvidar");
    }

    private static void probarRecorridos() {
        Posicion inicio = new Posicion(0, 0);
        exigir(simular(inicio, new Posicion(2, 0), "...", "...") == 2, "Avance directo");
        exigir(simular(inicio, new Posicion(2, 0), ".#.", "...") == 4, "Rodeo de un muro");
        // La V1 se para aquí por ciclo (PoliticaGridPrueba): con memoria llega
        exigir(simular(new Posicion(1, 0), new Posicion(1, 5),
                "....#.#.",
                "..#..#..",
                ".#..#.#.",
                "........",
                ".##....#",
                ".....###",
                ".....#.#",
                "#.....#.") > 0, "Laberinto pequeño");
        // Barrera en C con el objetivo dentro: hay que entrar por la abertura del oeste
        exigir(simular(new Posicion(6, 3), new Posicion(3, 3),
                ".......",
                ".#####.",
                ".#....#",
                ".#....#",
                ".#....#",
                ".#####.",
                ".......") > 0, "Barrera en C");
    }

    /** El segundo tramo vuelve por terreno ya conocido: no repite el rodeo de ida. */
    private static void probarMemoriaEntreDestinos() {
        String[] mapa = {
            "..........",
            "..........",
            "..######..",
            "..#....#..",
            "..#.......",
            "..######..",
            ".........."};
        Posicion fuera = new Posicion(5, 0);
        Posicion dentro = new Posicion(5, 4);
        PoliticaGridMemoria politica = new PoliticaGridMemoria();
        int ida = simular(politica, fuera, dentro, mapa);
        politica.reiniciar();
        int vuelta = simular(politica, dentro, fuera, mapa);
        int vueltaSinMemoria = simular(new PoliticaGridMemoria(), dentro, fuera, mapa);
        exigir(ida > 0 && vuelta > 0, "Ida y vuelta");
        // Ya sabe que buena parte del muro norte está cerrada: tantea menos que sin memoria
        // (16 pasos frente a 18; el óptimo con el mapa completo es 10)
        exigir(vuelta < vueltaSinMemoria,
                "La memoria acorta la vuelta: " + vuelta + " frente a " + vueltaSinMemoria);
    }

    private static void probarEnergia() {
        Posicion inicio = new Posicion(0, 0);
        Posicion objetivo = new Posicion(3, 0);
        PoliticaGridMemoria politica = new PoliticaGridMemoria();
        // Con 1 unidad no se mueve: llegaría con 0 y el run terminaría antes de la entrega
        for (int energia : new int[] {1, 0, -1}) {
            esperarParada("Energia insuficiente", () -> politica.aplicar(
                    new SensoresGrid(inicio, objetivo, Set.of(), "FINITE", energia)));
        }
        exigir(politica.aplicar(new SensoresGrid(inicio, objetivo, Set.of(), "FINITE", 2))
                == Direccion.ESTE, "Con 2 unidades se mueve");
        exigir(politica.aplicar(new SensoresGrid(new Posicion(1, 0), objetivo, Set.of(),
                "UNLIMITED", Integer.MAX_VALUE)) == Direccion.ESTE, "Sin límite de energía");
    }

    /** Objetivo encerrado: explora lo alcanzable y se para sin chocar. */
    private static void probarSinRuta() {
        esperarParada("No hay ruta", () -> simular(new Posicion(0, 0), new Posicion(3, 2),
                ".......",
                "..###..",
                "..#.#..",
                "..###..",
                "......."));
    }

    // --- Utilidades ---

    private static int simular(Posicion inicio, Posicion objetivo, String... mapa) {
        return simular(new PoliticaGridMemoria(), inicio, objetivo, mapa);
    }

    /** Pasos hasta llegar; falla la prueba si choca o no llega en un tope generoso. */
    private static int simular(
            PoliticaGridMemoria politica, Posicion inicio, Posicion objetivo, String... mapa) {
        Posicion pos = inicio;
        int limite = 10 * mapa.length * mapa[0].length();
        for (int pasos = 0; pasos <= limite; pasos++) {
            if (pos.equals(objetivo)) return pasos;
            Set<Direccion> bloqueadas = bloqueadas(pos, mapa);
            Direccion d = politica.aplicar(
                    new SensoresGrid(pos, objetivo, bloqueadas, "UNLIMITED", Integer.MAX_VALUE));
            exigir(!bloqueadas.contains(d), "Choque: " + d + " desde " + pos);
            pos = pos.mover(d);
        }
        throw new AssertionError("No llega en " + limite + " pasos");
    }

    private static Set<Direccion> bloqueadas(Posicion p, String... mapa) {
        Set<Direccion> resultado = EnumSet.noneOf(Direccion.class);
        for (Direccion d : Direccion.values()) {
            int x = p.x() + d.dx();
            int y = p.y() + d.dy();
            if (y < 0 || y >= mapa.length || x < 0 || x >= mapa[y].length()
                    || mapa[y].charAt(x) == '#') {
                resultado.add(d);
            }
        }
        return resultado;
    }

    private static void esperarParada(String motivo, Runnable prueba) {
        try {
            prueba.run();
        } catch (PoliticaGridMemoria.ParadaNavegacion e) {
            exigir(e.getMessage().startsWith(motivo), "Motivo inesperado: " + e.getMessage());
            return;
        }
        throw new AssertionError("Se esperaba una parada: " + motivo);
    }

    private static void exigir(boolean condicion, String mensaje) {
        if (!condicion) throw new AssertionError(mensaje);
    }

    private PoliticaGridMemoriaPrueba() {}
}
