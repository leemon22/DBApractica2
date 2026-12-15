package grid;

import java.util.Arrays;

/**
 * Tabla hash de celda (codificada con {@link MapaConocido#clave}) a entero, sin objetos por
 * entrada. Sustituye a HashMap&lt;Long, Integer&gt; en la navegación: el hash de Long para x &lt;&lt;
 * 32 | y vale x ^ y, así que miles de celdas colisionan y el mapa se degrada; aquí la clave se
 * mezcla antes de indexar. Direccionamiento abierto con sondeo lineal; no admite borrados.
 */
final class TablaCeldas {

    // Ninguna celda real tiene x = Integer.MIN_VALUE: sirve para marcar huecos libres
    private static final long VACIA = Long.MIN_VALUE;

    private long[] claves;
    private int[] valores;
    private int tamano;
    private int mascara;

    TablaCeldas() {
        this(1024);
    }

    TablaCeldas(int capacidadInicial) {
        int capacidad = Integer.highestOneBit(Math.max(16, capacidadInicial - 1)) << 1;
        reservar(capacidad);
    }

    int obtener(long clave, int siNoEsta) {
        int i = indice(clave);
        while (claves[i] != VACIA) {
            if (claves[i] == clave) return valores[i];
            i = (i + 1) & mascara;
        }
        return siNoEsta;
    }

    boolean contiene(long clave) {
        int i = indice(clave);
        while (claves[i] != VACIA) {
            if (claves[i] == clave) return true;
            i = (i + 1) & mascara;
        }
        return false;
    }

    void poner(long clave, int valor) {
        int i = indice(clave);
        while (claves[i] != VACIA) {
            if (claves[i] == clave) {
                valores[i] = valor;
                return;
            }
            i = (i + 1) & mascara;
        }
        claves[i] = clave;
        valores[i] = valor;
        // Carga máxima del 50 %: las búsquedas siguen siendo de uno o dos accesos
        if (++tamano * 2 > claves.length) crecer();
    }

    int tamano() {
        return tamano;
    }

    void vaciar() {
        Arrays.fill(claves, VACIA);
        tamano = 0;
    }

    private int indice(long clave) {
        // Multiplicación por la razón áurea (hash de Fibonacci): reparte bien claves consecutivas
        return (int) ((clave * 0x9E3779B97F4A7C15L) >>> 33) & mascara;
    }

    private void reservar(int capacidad) {
        claves = new long[capacidad];
        valores = new int[capacidad];
        Arrays.fill(claves, VACIA);
        mascara = capacidad - 1;
        tamano = 0;
    }

    private void crecer() {
        long[] viejasClaves = claves;
        int[] viejosValores = valores;
        reservar(claves.length * 2);
        for (int i = 0; i < viejasClaves.length; i++) {
            if (viejasClaves[i] != VACIA) poner(viejasClaves[i], viejosValores[i]);
        }
    }
}
