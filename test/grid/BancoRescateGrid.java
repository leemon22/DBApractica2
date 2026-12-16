package grid;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Banco local de la navegación del rescate (práctica 3), sin JADE ni DBA Lab.
 *
 * <p>Genera mapas grandes (1.000 × 1.000 como el M2, 10.000 × 10.000 como el M3) con varias
 * familias de obstáculos y una misión de 9 destinos encadenados (8 renos y la cabaña). Recorre la
 * misión completa con la V2 (Bug0, se reinicia en cada destino) y con {@link PoliticaGridMemoria}
 * (conserva el mapa entre destinos). Para cada uno cuenta movimientos, celdas repetidas (en ellas no
 * hace falta leer los bumpers), tiempo de cálculo y una estimación del tiempo real en DBA Lab.
 *
 * <p>No conocemos los mapas reales del M2 y el M3: las familias imitan lo que se vio en las
 * ejecuciones (muros largos, recintos con puerta, obstáculos sueltos) para comparar políticas, no
 * para predecir la cifra exacta.
 *
 * <pre>
 *   java -cp CLASES grid.BancoRescateGrid                  (1.000 y 10.000, todas las familias)
 *   java -cp CLASES grid.BancoRescateGrid 1000 5            (solo 1.000, 5 mapas por familia)
 *   java -cp CLASES grid.BancoRescateGrid 10000 1 muros     (una familia)
 * </pre>
 */
public final class BancoRescateGrid {

    private static final long SEMILLA = 2026L;
    private static final int DESTINOS = 9;

    // Segundos por movimiento en DBA Lab: 2 peticiones (bumpers + movimiento) y la pausa del bucle.
    // El run 4557 midió ~0,25 s con 4 peticiones por paso; con 2 debería quedar cerca de 0,12 s.
    private static final double[] SEGUNDOS_POR_MOVIMIENTO = {0.12, 0.25};

    private enum Familia {
        MUROS,
        RECINTOS,
        DISPERSOS,
        MIXTO
    }

    /** Mapa en un BitSet (1 bit por celda): el de 10.000 × 10.000 ocupa 12,5 MB. */
    private record Mapa(String nombre, int lado, BitSet obstaculos) {
        boolean libre(int x, int y) {
            return x >= 0 && y >= 0 && x < lado && y < lado && !obstaculos.get(y * lado + x);
        }

        Set<Direccion> bloqueadas(Posicion p) {
            Set<Direccion> b = EnumSet.noneOf(Direccion.class);
            for (Direccion d : Direccion.values()) {
                if (!libre(p.x() + d.dx(), p.y() + d.dy())) b.add(d);
            }
            return b;
        }

        void bloquear(int x, int y) {
            if (x >= 0 && y >= 0 && x < lado && y < lado) obstaculos.set(y * lado + x);
        }

        void liberar(int x, int y) {
            if (x >= 0 && y >= 0 && x < lado && y < lado) obstaculos.clear(y * lado + x);
        }
    }

    /** Misión: posición inicial, 9 destinos y la longitud del camino más corto de cada tramo. */
    private record Mision(Posicion inicio, List<Posicion> destinos, int[] optimos) {
        int optimoTotal() {
            int s = 0;
            for (int o : optimos) s += o;
            return s;
        }
    }

    /** Resultado de recorrer una misión con una política. */
    private static final class Resultado {
        boolean completa = true;
        String fallo = "";
        int tramosCompletos;
        long movimientos;
        long repetidas; // movimientos a celdas ya visitadas: no hace falta leer bumpers
        long nanosCalculo;
        long maxNanosPaso;
        long peorTramoExtra;
    }

    private interface Navegador {
        Direccion decidir(SensoresGrid s);

        void nuevoDestino();
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.ROOT);
        List<Integer> lados = new ArrayList<>(List.of(1000, 10000));
        int mapasPorFamilia1k = 5;
        int mapasPorFamilia10k = 1;
        List<Familia> familias = List.of(Familia.values());
        if (args.length >= 1) lados = List.of(Integer.parseInt(args[0]));
        if (args.length >= 2) {
            mapasPorFamilia1k = mapasPorFamilia10k = Integer.parseInt(args[1]);
        }
        if (args.length >= 3) familias = List.of(Familia.valueOf(args[2].toUpperCase()));

        for (int lado : lados) {
            int mapas = lado <= 1000 ? mapasPorFamilia1k : mapasPorFamilia10k;
            System.out.printf("%n=== Mapas %d x %d, %d destinos por misión ===%n", lado, lado,
                    DESTINOS);
            for (Familia familia : familias) {
                for (int i = 0; i < mapas; i++) {
                    ejecutarMapa(familia, lado, i);
                }
            }
        }
    }

    private static void ejecutarMapa(Familia familia, int lado, int indice) {
        Random random = new Random(SEMILLA + 31L * lado + 1009L * familia.ordinal() + indice);
        Mapa mapa = generar(familia, lado, random, familia + "-" + lado + "-" + indice);
        Mision mision = generarMision(mapa, random);
        System.out.printf("%n%s: %.1f %% obstáculos, camino óptimo de la misión %d%n",
                mapa.nombre(), 100.0 * mapa.obstaculos().cardinality() / ((double) lado * lado),
                mision.optimoTotal());

        // V2: una política nueva por run; reiniciar() en cada destino, como hacía el buscador.
        PoliticaGridV2 v2 = new PoliticaGridV2();
        imprimir("V2", mision, recorrer(mapa, mision, new Navegador() {
            public Direccion decidir(SensoresGrid s) {
                return v2.aplicar(s);
            }

            public void nuevoDestino() {
                v2.reiniciar();
            }
        }));

        PoliticaGridMemoria memoria = new PoliticaGridMemoria();
        imprimir("Memoria", mision, recorrer(mapa, mision, new Navegador() {
            public Direccion decidir(SensoresGrid s) {
                return memoria.aplicar(s);
            }

            public void nuevoDestino() {
                memoria.reiniciar();
            }
        }));
    }

    // --- Simulación ---

    private static Resultado recorrer(Mapa mapa, Mision mision, Navegador nav) {
        Resultado r = new Resultado();
        Set<Posicion> visitadas = new HashSet<>();
        Posicion pos = mision.inicio();
        visitadas.add(pos);
        for (int t = 0; t < mision.destinos().size(); t++) {
            Posicion destino = mision.destinos().get(t);
            nav.nuevoDestino();
            long limite = 20L * mision.optimos()[t] + 20L * mapa.lado();
            long pasos = 0;
            while (!pos.equals(destino)) {
                if (pasos++ > limite) {
                    return fallo(r, "tramo " + (t + 1) + ": más de " + limite + " pasos");
                }
                Set<Direccion> bloqueadas = mapa.bloqueadas(pos);
                SensoresGrid s = new SensoresGrid(pos, destino, bloqueadas, "INFINITE", 0);
                Direccion d;
                long t0 = System.nanoTime();
                try {
                    d = nav.decidir(s);
                } catch (RuntimeException e) {
                    return fallo(r, "tramo " + (t + 1) + ", paso " + pasos + ": "
                            + e.getMessage());
                }
                long dt = System.nanoTime() - t0;
                r.nanosCalculo += dt;
                r.maxNanosPaso = Math.max(r.maxNanosPaso, dt);
                if (bloqueadas.contains(d)) {
                    return fallo(r, "CHOQUE en tramo " + (t + 1) + ": " + d + " desde " + pos);
                }
                pos = pos.mover(d);
                r.movimientos++;
                if (!visitadas.add(pos)) r.repetidas++;
            }
            r.tramosCompletos++;
            r.peorTramoExtra = Math.max(r.peorTramoExtra, pasos - mision.optimos()[t]);
        }
        return r;
    }

    private static Resultado fallo(Resultado r, String motivo) {
        r.completa = false;
        r.fallo = motivo;
        return r;
    }

    private static void imprimir(String nombre, Mision mision, Resultado r) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("  %-8s ", nombre));
        if (!r.completa) {
            sb.append(String.format("NO COMPLETA (%d/%d tramos, %d movs): %s", r.tramosCompletos,
                    DESTINOS, r.movimientos, r.fallo));
            System.out.println(sb);
            return;
        }
        double ratio = (double) r.movimientos / mision.optimoTotal();
        sb.append(String.format("%7d movs (x%.2f del óptimo, peor tramo +%d), %d repetidas",
                r.movimientos, ratio, r.peorTramoExtra, r.repetidas));
        sb.append(String.format(", cálculo %.1f s (máx %.0f ms/paso)", r.nanosCalculo / 1e9,
                r.maxNanosPaso / 1e6));
        sb.append(", DBA Lab ≈");
        for (double s : SEGUNDOS_POR_MOVIMIENTO) {
            sb.append(String.format(" %.1f h (%.2f s/mov)", r.movimientos * s / 3600.0, s));
        }
        System.out.println(sb);
    }

    // --- Generación de mapas ---

    private static Mapa generar(Familia familia, int lado, Random random, String nombre) {
        Mapa mapa = new Mapa(nombre, lado, new BitSet(lado * lado));
        switch (familia) {
            case MUROS -> muros(mapa, random, lado / 8);
            case RECINTOS -> recintos(mapa, random, lado / 25, 4);
            case DISPERSOS -> dispersos(mapa, random, 0.12);
            case MIXTO -> {
                muros(mapa, random, lado / 20);
                recintos(mapa, random, lado / 60, 2);
                dispersos(mapa, random, 0.05);
            }
        }
        return mapa;
    }

    /** Muros rectos de grosor 1 y longitud entre el 2 % y el 50 % del lado. */
    private static void muros(Mapa mapa, Random random, int cantidad) {
        int lado = mapa.lado();
        for (int i = 0; i < cantidad; i++) {
            boolean horizontal = random.nextBoolean();
            int largo = lado / 50 + random.nextInt(lado / 2 - lado / 50);
            int x = random.nextInt(lado);
            int y = random.nextInt(lado);
            for (int k = 0; k < largo; k++) {
                mapa.bloquear(horizontal ? x + k : x, horizontal ? y : y + k);
            }
        }
    }

    /**
     * Recintos rectangulares con una sola puerta y barreras en U de gran tamaño abiertas hacia un
     * lado al azar: obligan a entrar o salir por un sitio concreto.
     */
    private static void recintos(Mapa mapa, Random random, int cantidad, int grandes) {
        int lado = mapa.lado();
        for (int i = 0; i < cantidad + grandes; i++) {
            boolean grande = i >= cantidad;
            int ancho = grande ? lado / 6 + random.nextInt(lado / 6) : lado / 100 + random.nextInt(
                    lado / 12);
            int alto = grande ? lado / 6 + random.nextInt(lado / 6) : lado / 100 + random.nextInt(
                    lado / 12);
            int x0 = random.nextInt(Math.max(1, lado - ancho));
            int y0 = random.nextInt(Math.max(1, lado - alto));
            int x1 = x0 + ancho;
            int y1 = y0 + alto;
            for (int x = x0; x <= x1; x++) {
                mapa.bloquear(x, y0);
                mapa.bloquear(x, y1);
            }
            for (int y = y0; y <= y1; y++) {
                mapa.bloquear(x0, y);
                mapa.bloquear(x1, y);
            }
            int lateral = random.nextInt(4);
            if (grande) {
                // U: se quita un lado entero
                for (int k = 0; k <= (lateral % 2 == 0 ? ancho : alto); k++) {
                    switch (lateral) {
                        case 0 -> mapa.liberar(x0 + k, y0);
                        case 1 -> mapa.liberar(x1, y0 + k);
                        case 2 -> mapa.liberar(x0 + k, y1);
                        default -> mapa.liberar(x0, y0 + k);
                    }
                }
            } else {
                // Puerta de 3 celdas en un lado al azar
                int c = 1 + random.nextInt(Math.max(1, (lateral % 2 == 0 ? ancho : alto) - 4));
                for (int k = 0; k < 3; k++) {
                    switch (lateral) {
                        case 0 -> mapa.liberar(x0 + c + k, y0);
                        case 1 -> mapa.liberar(x1, y0 + c + k);
                        case 2 -> mapa.liberar(x0 + c + k, y1);
                        default -> mapa.liberar(x0, y0 + c + k);
                    }
                }
            }
        }
    }

    private static void dispersos(Mapa mapa, Random random, double densidad) {
        int lado = mapa.lado();
        long total = (long) (densidad * lado * (long) lado);
        for (long i = 0; i < total; i++) {
            mapa.bloquear(random.nextInt(lado), random.nextInt(lado));
        }
    }

    // --- Misión ---

    private static Mision generarMision(Mapa mapa, Random random) {
        Posicion inicio = celdaLibre(mapa, random);
        List<Posicion> destinos = new ArrayList<>();
        int[] optimos = new int[DESTINOS];
        Posicion desde = inicio;
        while (destinos.size() < DESTINOS) {
            Posicion destino = celdaLibre(mapa, random);
            int optimo = caminoMasCorto(mapa, desde, destino);
            if (optimo <= 0) continue; // inalcanzable o el mismo sitio: se sortea otro
            optimos[destinos.size()] = optimo;
            destinos.add(destino);
            desde = destino;
        }
        return new Mision(inicio, destinos, optimos);
    }

    private static Posicion celdaLibre(Mapa mapa, Random random) {
        while (true) {
            int x = random.nextInt(mapa.lado());
            int y = random.nextInt(mapa.lado());
            if (mapa.libre(x, y)) return new Posicion(x, y);
        }
    }

    /**
     * Búsqueda en anchura con el mapa completo: la referencia de lo mínimo posible. Avanza por
     * niveles, así que el primer nivel que contiene la meta es su distancia. -1 si no hay camino.
     */
    private static int caminoMasCorto(Mapa mapa, Posicion origen, Posicion meta) {
        BitSet vistas = new BitSet(mapa.lado() * mapa.lado());
        vistas.set(origen.y() * mapa.lado() + origen.x());
        List<Posicion> nivel = List.of(origen);
        for (int distancia = 0; !nivel.isEmpty(); distancia++) {
            List<Posicion> siguiente = new ArrayList<>();
            for (Posicion celda : nivel) {
                if (celda.equals(meta)) return distancia;
                for (Direccion d : Direccion.values()) {
                    Posicion vecina = celda.mover(d);
                    int indice = vecina.y() * mapa.lado() + vecina.x();
                    if (mapa.libre(vecina.x(), vecina.y()) && !vistas.get(indice)) {
                        vistas.set(indice);
                        siguiente.add(vecina);
                    }
                }
            }
            nivel = siguiente;
        }
        return -1;
    }

    private BancoRescateGrid() {
    }
}
