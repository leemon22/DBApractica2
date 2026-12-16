# DBA · Prácticas 2 y 3 — Agentes que perciben, actúan y se comunican

Diseño Basado en Agentes (UGR) · Curso 2026/2027

Agentes JADE que interactúan con **DBA Lab**, el laboratorio remoto que mantiene el estado oficial de cada entorno. El agente percibe mediante sensores, decide con una política y solicita acciones; el laboratorio valida cada acción y determina el resultado del *run*.

El proyecto reúne los dos bloques de la práctica 2 y la práctica 3:

| Bloque | Objetivo | Estado |
|---|---|---|
| [Parte 1: Termostato](#parte-1-termostato) | Mantener la temperatura dentro de los límites hasta que DBA Lab confirme `SUCCEEDED`. | Resuelto y defendido |
| [Parte 2: Grid](#parte-2-grid) | Llegar al objetivo en una cuadrícula sin colisionar y antes de agotar la energía. | 19 de 19 retos resueltos con `PoliticaGridV2` |
| [Parte 3: Rescate](#parte-3-rescate) | Coordinar cuatro agentes con mensajes FIPA ACL para recoger a ocho renos y llevarlos a la cabaña. | M1, M2 y M3 resueltos |

**Entregas del código:** práctica 2, miércoles 25/11/2026; práctica 3, miércoles 16/12/2026.

---

## Estructura del repositorio

Un único proyecto NetBeans (Ant). Cada bloque es un paquete propio y todos reutilizan el paquete común `base`.

```text
DBApractica2/
├── src/
│   ├── base/          # Común a todos: agente, bucle, cliente HTTP, configuración, interfaces
│   ├── termostato/    # Parte 1
│   ├── grid/          # Parte 2, y la navegación de la parte 3
│   ├── rescate/       # Parte 3: agentes, protocolo y conexión con DBA Lab
│   └── lanzadores/    # Puntos de entrada (un main por bloque)
├── test/              # Pruebas locales, sin VPN ni token
├── docs/              # Memoria, protocolo y diagrama de secuencia de la parte 3
├── lib/               # jade.jar y gson-2.15.0.jar (no se versiona)
├── config.properties  # URL y token personal (no se versiona)
├── build.xml          # Ant / NetBeans
└── nbproject/
```

## Requisitos y configuración

- Java JDK 25 (`javac.source`/`javac.target` = 25 en `nbproject/project.properties`).
- Apache NetBeans.
- JADE 4.6.0 y Gson 2.15.0.
- Conexión a la red de la UGR o a su VPN para acceder a DBA Lab.

### Bibliotecas

Crear la carpeta `lib/` en la raíz del proyecto con:

```text
lib/
├── jade.jar
└── gson-2.15.0.jar
```

- `jade.jar`: dentro de `JADE-all-4.6.0.zip` → `JADE-bin-4.6.0.zip` → `jade/lib/jade.jar`.
- `gson-2.15.0.jar`: se descarga de Maven Central (`https://repo1.maven.org/maven2/com/google/code/gson/gson/2.15.0/gson-2.15.0.jar`).

Las rutas ya están configuradas en `nbproject/project.properties`. La carpeta `lib/` está en `.gitignore`, así que cada integrante debe crearla en su equipo.

### Configuración de DBA Lab

Crear `config.properties` en la raíz del proyecto (junto a `build.xml`):

```properties
DBA_API_URL=http://orca.ugr.es:8080/api/v1
DBA_TOKEN=TU_TOKEN_PERSONAL
```

La URL **debe terminar en `/api/v1`**: `ClienteHttpDba` le concatena directamente rutas como `/challenges`, y sin ese prefijo todas las peticiones fallan.

**Cada integrante usa su propio token, que no se comparte ni dentro del grupo.** `config.properties` está excluido mediante `.gitignore`; comprobad antes de cada commit que no aparece en `git status`.

### Ejecución

| Bloque | Clase a ejecutar en NetBeans |
|---|---|
| Termostato | `lanzadores.LanzadorTermostato` (clase principal del proyecto) |
| Grid | `lanzadores.LanzadorGrid` |
| Rescate | `lanzadores.LanzadorRescate`, con el reto como argumento: 20, 21 o 22 |

Se inicia el agente y las percepciones y acciones se muestran por consola (el termostato abre además la interfaz de JADE, RMA). En Grid, el reto se elige en un menú por consola; para lanzarlo sin menú, se indica su ID con `DBA_CHALLENGE_ID` en `config.properties` o como variable de entorno (`DBA_CHALLENGE_ID=13 make grid`). Con `make termostato` y `make grid` se compila y ejecuta cada bloque.

También se puede compilar y ejecutar desde terminal, situándose en la raíz del proyecto (ahí se busca `config.properties`):

```bash
javac -d build/classes -cp lib/jade.jar:lib/gson-2.15.0.jar $(find src -name "*.java")
java -cp build/classes:lib/jade.jar:lib/gson-2.15.0.jar lanzadores.LanzadorTermostato
```

En Windows el separador del classpath es `;` en lugar de `:`. Cada ejecución inicia un *run* real en DBA Lab con el token propio. Un *run* caduca a los cinco minutos desde su inicio o desde la última acción aplicada; leer sensores no reinicia ese plazo.

---

## Arquitectura común (`base`)

Ambos bloques siguen el mismo ciclo de agente situado: `BucleAgentico` comprueba que el *run* está `ACTIVE` en su método `antes()`, lee los sensores del `Entorno`, pide una acción a la `Politica`, la ejecuta y valida el resultado en `despues()`, hasta recibir un estado terminal (`SUCCEEDED`, `FAILED`, `EXPIRED` o `INTERRUPTED`).

```mermaid
classDiagram
    namespace Base {
        class Sensor {
            <<interface>>
        }
        class Accion {
            <<interface>>
        }
        class Configuracion {
            +getUrlApi()
            +getToken()
        }
        class ClienteHttpDba {
            +setTiempoEsperaMs(ms)
            +getRetos() List~InfoReto~
            +iniciarRun(challengeId) EstadoControl
            +consultarSensor(runId, sensorId) LecturaSensor
            +enviarAccion(runId, actionCode) RespuestaAccion
            +consultarEstado(runId) EstadoControl
            +cerrarRun(runId) EstadoControl
        }
        class EstadoControl {
            <<record>>
            +runId
            +runStatus
            +reasonCode
            +isActivo()
        }
        class ComponentesAgente~S,A~ {
            <<record>>
            +entorno
            +bucle
        }
        class Entorno~S,A~ {
            <<abstract>>
            +iniciarRun()*
            +leerSensores()* S
            +ejecutarAccion(A)*
            +isActivo() boolean
            +getEstadoControl() Optional~EstadoControl~
            +cerrarRun()
        }
        class Visualizador~S,A~ {
            <<interface>>
            +mostrarInicio(runId, estado)
            +mostrarPercepcion(S)
            +mostrarAccion(A, resultado, nuevoEstado)
            +mostrarFin(estadoFinal)
            +mostrarMensaje(mensaje)
        }
        class Politica~S,A~ {
            <<interface>>
            +aplicar(S) A
        }
        class Agente~S,A~ {
            <<abstract>>
            #iniciar()* ComponentesAgente
            #setup()
            #takeDown()
        }
        class BucleAgentico~S,A~ {
            #antes()
            #despues()
            +action()
            +done()
        }
    }

    Entorno ..> Sensor : usa S
    Entorno ..> Accion : usa A
    Entorno o-- Visualizador : notifica
    Politica ..> Sensor : percibe S
    Politica ..> Accion : decide A
    Agente *-- BucleAgentico : ejecuta
    Agente *-- Entorno : gestiona
    Agente ..> ComponentesAgente : recibe de iniciar()
    BucleAgentico --> Entorno : usa
    BucleAgentico --> Politica : usa
    Entorno --> ClienteHttpDba : usa
    ClienteHttpDba ..> Configuracion : lee
```

- **Contratos `Sensor` y `Accion`:** tipan fuertemente `Entorno<S, A>`, `Politica<S, A>`, `Agente<S, A>` y `BucleAgentico<S, A>` sin necesidad de casts inseguros ni supresión de advertencias.
- **Protección contra saturación y protocolo HTTP:** `BucleAgentico` incluye un retardo configurable entre ciclos (50 ms por defecto) para respetar la concurrencia del laboratorio compartido. `ClienteHttpDba` aplica un timeout de petición de 15 segundos y cabecera `Content-Type` solo en peticiones con cuerpo.
- **Ciclo de vida y cierre:** `Agente` es abstracto y coordina `iniciar()` (que devuelve `ComponentesAgente`), `entorno.iniciarRun()` y `addBehaviour(bucle)`. En `takeDown()` invoca automáticamente `entorno.cerrarRun()` para no dejar runs zombie bloqueando el token del alumno.

---

## Parte 1: Termostato

### Entorno

Cámara refrigerada. Cada acción aplicada avanza la simulación y puede sufrir una perturbación externa. La temperatura debe permanecer dentro de los límites, extremos incluidos. No usa energía. Alcanzar la temperatura orientativa no completa el reto: lo completa el resultado oficial `SUCCEEDED`.

| Sensor | Campos de `value` |
|---|---|
| `thermostat.temperature` | `celsius` |
| `thermostat.limits` | `lower`, `upper` |
| `thermostat.target` | `celsius` |

| Acción | Código |
|---|---|
| Encender refrigeración | `thermostat.refrigeration.on` |
| Apagar refrigeración | `thermostat.refrigeration.off` |

### Diseño

| Clase | Responsabilidad |
|---|---|
| `SensoresTermostato` | *Record* inmutable con la temperatura actual y un `LimitesTermostato` que contiene límites y objetivo. Implementa `Sensor`, sin dependencias de JSON. |
| `AccionTermostato` | *Enum* `ON`/`OFF` que implementa `Accion`. El entorno traduce cada decisión al código de la API. |
| `VisualizadorTermostato` | Implementa `Visualizador<SensoresTermostato, AccionTermostato>`, formateando percepciones, acciones y estados por consola. |
| `EntornoTermostato` | Extiende `Entorno<SensoresTermostato, AccionTermostato>` sobre DBA Lab. Valida sensores/acciones, inicia el run, lee percepciones y ejecuta acciones delegando la presentación en el visualizador. |
| `PoliticaTermostato` | Implementa `Politica<SensoresTermostato, AccionTermostato>`: enciende refrigeración si `temperaturaActual >= temperaturaObjetivo`; en caso contrario la apaga. |
| `AgenteTermostato` | Extiende `base.Agente`, instanciando en `iniciar()` el entorno, la política y el bucle agéntico del termostato. |
| `BucleAgentico` | Bucle común de Base, usado directamente por el termostato. Comprueba la actividad antes y después de cada acción. |

```mermaid
classDiagram
    EntornoTermostato --|> Entorno : extiende
    PoliticaTermostato ..|> Politica : implementa
    VisualizadorTermostato ..|> Visualizador : implementa
    AgenteTermostato --|> Agente : extiende
    AgenteTermostato ..> BucleAgentico : crea
    EntornoTermostato --> ClienteHttpDba : usa
    EntornoTermostato o-- VisualizadorTermostato : notifica
    EntornoTermostato ..> SensoresTermostato : crea
    PoliticaTermostato ..> SensoresTermostato : lee
    PoliticaTermostato ..> AccionTermostato : decide
```

### Resultados

| Run | Estado final | Acciones aplicadas |
|---|---|---:|
| 368 | `SUCCEEDED` | 10 de 10 |
| 382 | `SUCCEEDED` | 10 de 10 |
| 1686 | `SUCCEEDED` | 10 de 10 |

---

## Parte 2: Grid

### Entorno

Cuadrícula con movimientos cardinales. `x` es la columna desde la izquierda e `y` la fila desde arriba. El agente **no recibe el mapa**: decide con sus percepciones y con lo que recuerda del recorrido. Entrar en un obstáculo o salir de los límites **termina el run**. La energía es finita y llegar al objetivo antes de agotarla forma parte de resolver el reto.

| Sensor | Campos de `value` |
|---|---|
| `grid.position` | `x`, `y` |
| `grid.target` | `x`, `y` |
| `grid.bumpers` | `north`, `east`, `south`, `west` (`true` = celda bloqueada por obstáculo o límite) |
| `grid.energy` | `mode` (`FINITE`), `remaining` |

| Acción | Código |
|---|---|
| Norte / Este / Sur / Oeste | `grid.move.north` / `grid.move.east` / `grid.move.south` / `grid.move.west` |

La respuesta a una acción no incluye la posición ni la energía nuevas; hay que volver a leerlas si el *run* sigue activo.

**Retos:**
- Primera tanda (5 puntos): Campo abierto, Muro vertical, Muro horizontal, Muro diagonal, Barrera en U, Barrera en arco y Barrera en C (10 × 10).
- Segunda tanda (4 puntos): 11 mundos desconocidos que el agente debe explorar, de unas 50 filas. Son Corredores horizontales, Corredores verticales, Barrera triangular, Recintos conectados, Barreras en U y L, Laberinto central, Bloques conectados, Disco con hendidura, Pasillos estrechos y Obstáculos dispersos A y B.

**Energía (verificado en DBA Lab):** cada movimiento cuesta 1 de energía y leer sensores no cuesta nada. Cada reto tiene su presupuesto, entre 2,7 y 4,5 veces la distancia Manhattan entre inicio y objetivo en los retos medidos (por ejemplo, 220 en Corredores horizontales y 160 en Barreras en U y L).

Los retos se seleccionan por `environmentType` (`GRID_2D`) y capacidades anunciadas, nunca por un ID fijo.

### Diseño

Navegación por **seguimiento de muros: Bug0 con progreso y elección dinámica de mano** (Tema 2, indicación del profesor). El agente solo percibe sus cuatro vecinas, así que no planifica sobre un mapa: avanza hacia el objetivo mientras puede y rodea los obstáculos cuando no.

El repositorio cuenta con dos implementaciones de la política:
- **`PoliticaGrid` (V1, referencia en `test/grid`):**
  - **ACERCAMIENTO:** se mueve a la primera dirección libre que reduce la distancia Manhattan al objetivo, con desempate fijo N, E, S, O.
  - **SEGUIMIENTO:** si ninguna dirección que acerca está libre, guarda la distancia `d0`, elige mano (la celda lateral libre más cercana al objetivo) y rodea el obstáculo hasta que está más cerca que `d0`, el camino hacia el objetivo está libre y el objetivo queda en el lado libre, el contrario al muro (*criterio lateral*).
- **`PoliticaGridV2` (V2, optimizada y activa en `AgenteGrid`):**
  - **Eje dominante:** en modo acercamiento prioriza el eje cartesiano de mayor separación relativa ($|dx|$ vs $|dy|$), evitando el sesgo fijo hacia el norte.
  - **Inercia direccional:** en empates diagonales a 45° ($|dx| == |dy|$), mantiene la dirección previa para evitar zigzags en escalera y ahorrar giros.
  - **Elección informada de mano:** compara la distancia proyectada al objetivo tras girar a ambos lados antes de fijar la mano (izquierda o derecha).
  - **Despegue coherente por lado libre:** al cumplir progreso estricto ($h < d_0$) y confirmar vía producto escalar que la salida apunta al semiplano del objetivo ($\vec{v}_{\text{obj}} \cdot \vec{u}_{\text{salida}} > 0$), despega por la casilla perpendicular opuesta al muro.
  - **Detección de ciclos y ciclo de vida:** memoria inmutable con `EstadoSeguimiento` en `Set` para invertir la mano ante bucles o lanzar `ParadaNavegacion`, junto con `reiniciar()` para reutilización en pruebas.
- **Seguridad:** nunca se envía un movimiento hacia una dirección con *bumper* a `true`.

| Clase | Responsabilidad | Responsable | Estado |
|---|---|---|---|
| `Direccion` | *Enum* N/E/S/O: desplazamiento (dx, dy) y giros relativos. Es la acción semántica pura del agente en la cuadrícula. | Rodrigo / Martín | Hecho |
| `Posicion` | *Record* (x, y) con distancia Manhattan y movimiento a la vecina. | Rodrigo / Martín | Hecho |
| `SensoresGrid` | *Record* con posición, objetivo, direcciones bloqueadas y energía. | Rodrigo / Martín | Hecho |
| `VisualizadorGridCli` | Implementa `Visualizador<SensoresGrid, Direccion>`, mostrando métricas, mapa ASCII autoescalable y selección interactiva de mapas por CLI. | Pedro | Hecho |
| `EntornoGrid` | Extiende `Entorno<SensoresGrid, Direccion>` sobre DBA Lab. Gestiona la selección del mapa/reto, lee percepciones, cachea objetivo y ejecuta movimientos. | Pedro | Hecho |
| `PoliticaGrid` (en `test/grid`) | Referencia de pruebas que implementa `Politica<SensoresGrid, Direccion>` (V1 inicial) con máquina de estados ACERCAMIENTO / SEGUIMIENTO y salida por criterio lateral. | Rodrigo | Hecho |
| `PoliticaGridV2` | Implementa `Politica<SensoresGrid, Direccion>` (V2 optimizada, activa) con eje dominante, inercia direccional, despegue coherente y ciclo de vida. | Rodrigo / Pedro | Hecho |
| `AgenteGrid` | Extiende `base.Agente`, instanciando el entorno, política (`PoliticaGridV2`) y bucle para Grid; se crea sin argumentos de JADE. | Pedro | Hecho |
| `BucleAgenticoGrid` | Extiende `base.BucleAgentico`, gestionando navegación, parada y reinicio entre runs. Captura las paradas de la política V2 activa. | Pedro | Hecho |
| `LanzadorGrid` | Punto de entrada que arranca JADE e inicia `AgenteGrid`. | Pedro | Hecho |
| Detección de ciclos y control de energía | Ante un ciclo, cambia de mano y desanda el último paso; si se repite, se para. También se para si la energía finita se agota. Dentro de `PoliticaGrid` y `PoliticaGridV2`. | Martín / Pedro | Hecho |
| `SimuladorGrid` | `Entorno` local con los 7 mapas del guion, para probar sin VPN ni runs. | Cristina | Pendiente |
| `PoliticaGridPrueba` | Pruebas de V1 y V2 con mapas sintéticos pequeños. | Martín / Pedro | Hecho |
| `BancoMapasGrid` | Banco de V1 contra V2 sobre los 7 mapas del guion y mapas aleatorios. | Rodrigo | Hecho |

### Pruebas locales

Las dos pruebas de las políticas solo necesitan el JDK (sin JADE, VPN ni runs). La V1 está en `test/grid/` como referencia. Desde la raíz del proyecto, en Bash:

```bash
clases_grid=$(mktemp -d)
javac -d "$clases_grid" src/base/{Accion,Sensor,Politica}.java \
  src/grid/{Direccion,Posicion,SensoresGrid,PoliticaGridV2,MapaConocido,PoliticaGridMemoria}.java \
  test/grid/{PoliticaGrid,PoliticaGridPrueba,BancoMapasGrid}.java
java -cp "$clases_grid" grid.PoliticaGridPrueba     # casos sintéticos de V1 y V2
java -cp "$clases_grid" grid.BancoMapasGrid         # banco completo
```

`BancoMapasGrid` ejecuta la V1, la V2 y la política con memoria de la parte 3 sobre los mismos casos:
- Los 7 mapas de la primera tanda (transcritos de `Pr2.pdf`), con todas las combinaciones de inicio y objetivo en celdas libres: 59.290 casos.
- 300 mapas aleatorios de obstáculos sueltos y 300 de muros largos, de hasta 20 × 20.

De cada política informa cuántos casos llegan, se paran por ciclo, entran en bucle, chocan o dan error, y cuántos pasos de más dan respecto a la distancia Manhattan. Termina con código 1 si hay algún choque o error. Cada fallo se lista como un comando `traza` que dibuja su recorrido:

```bash
java -cp "$clases_grid" grid.BancoMapasGrid traza "Barrera en C" 9 6 6 6 v2
```

### Comparación de V1 y V2

| | V1 (`PoliticaGrid`) | V2 (`PoliticaGridV2`) |
|---|---|---|
| 7 mapas del guion, en el banco | 100 % | 100 % |
| Mapas aleatorios con muros, en el banco (12.000 casos) | 11.999 | 11.974 |
| Retos de DBA Lab resueltos | 17 de 19 (fallan 13 y 18 por energía) | **19 de 19** |

Se entrega la **V2** porque es la que resuelve todos los retos oficiales. Las dos fallan por la misma razón: ante un muro largo eligen el lado por el que rodearlo mirando solo la celda vecina, y si es el lado largo agotan la energía. La V2 acierta en más retos oficiales, aunque en el reto 9 va justa: necesita 211 movimientos de 220.

```mermaid
classDiagram
    EntornoGrid --|> Entorno : extiende
    PoliticaGrid ..|> Politica : implementa
    PoliticaGridV2 ..|> Politica : implementa
    VisualizadorGridCli ..|> Visualizador : implementa
    AgenteGrid --|> Agente : extiende
    BucleAgenticoGrid --|> BucleAgentico : extiende
    EntornoGrid --> ClienteHttpDba : usa
    EntornoGrid o-- Visualizador : notifica
    VisualizadorGridSwing ..|> Visualizador : implementa
    EntornoGrid ..> SensoresGrid : crea
    SensoresGrid --> Posicion : contiene
    PoliticaGrid ..> SensoresGrid : lee
    PoliticaGrid ..> Direccion : decide
    PoliticaGridV2 ..> SensoresGrid : lee
    PoliticaGridV2 ..> Direccion : decide
```

### Pendiente de confirmar con el profesor

- Si los retos se resuelven una vez por grupo o con el token de cada integrante.

### Resultados

Todos los retos dan `SUCCEEDED` con la V2. Las filas sin número de run se resolvieron con el token de otro integrante y falta registrar el run.

| ID | Reto | Tanda | Política | Run | Estado final | Energía restante |
|---|---|---|---|---|---|---|
| 2 | Campo abierto | 1 | V2 | | `SUCCEEDED` | |
| 3 | Muro vertical | 1 | V2 | | `SUCCEEDED` | |
| 4 | Muro horizontal | 1 | V2 | | `SUCCEEDED` | |
| 5 | Muro diagonal | 1 | V2 | | `SUCCEEDED` | |
| 6 | Barrera en U | 1 | V2 | | `SUCCEEDED` | |
| 7 | Barrera en arco | 1 | V2 | | `SUCCEEDED` | |
| 8 | Barrera en C | 1 | V2 | | `SUCCEEDED` | |
| 9 | Corredores horizontales | 2 | V2 | | `SUCCEEDED` (con 220 de energía) | |
| 9 | Corredores horizontales | 2 | V1 | 3142 | `SUCCEEDED` | 105 de 210 |
| 10 | Corredores verticales | 2 | V2 | | `SUCCEEDED` | |
| 11 | Barrera triangular | 2 | V2 | | `SUCCEEDED` | |
| 12 | Recintos conectados | 2 | V2 | | `SUCCEEDED` | |
| 13 | Barreras en U y L | 2 | V2 | 3143 | `SUCCEEDED` | 53 de 160 |
| 14 | Laberinto central | 2 | V2 | | `SUCCEEDED` | |
| 15 | Bloques conectados | 2 | V2 | | `SUCCEEDED` | |
| 16 | Disco con hendidura | 2 | V2 | | `SUCCEEDED` | |
| 17 | Pasillos estrechos | 2 | V2 | | `SUCCEEDED` | |
| 18 | Obstáculos dispersos A | 2 | V2 | 3145 | `SUCCEEDED` | 87 de 200 |
| 19 | Obstáculos dispersos B | 2 | V2 | | `SUCCEEDED` | |

Runs fallidos que sirvieron para comparar las políticas:
- **3141:** V2 en el reto 9 con 210 de energía. Se quedó a 1 celda del objetivo, antes de que el profesor subiera la energía a 220.
- **3144 y 3146:** V1 en los retos 13 y 18. Los dos acabaron en `ENERGY_EXHAUSTED`.

---

## Parte 3: Rescate

Cuatro agentes JADE se coordinan con mensajes FIPA ACL: Santa, el buscador, Rudolph y el elfo traductor. La explicación completa está en:

- [docs/memoria.md](docs/memoria.md): decisiones de comunicación, navegación y resultados.
- [docs/protocolo.md](docs/protocolo.md): conversaciones y tratamiento de errores, con el diagrama de secuencia.

| Pieza | Clases |
|---|---|
| Agentes | `AgenteSanta`, `AgenteBuscador`, `AgenteRudolph`, `AgenteElfo` |
| Comunicación | `Conversacion`, `Idioma`, `Traductor`, `Objetivo` |
| Conexión con DBA Lab | `ClienteRescate`, `LaboratorioDba`, `EntornoBuscadorDba` |
| Navegación (paquete `grid`) | `PoliticaGridMemoria`, `MapaConocido` |

```bash
make rescate-simulado      # misión completa contra un DBA Lab en memoria, sin VPN ni token
make rescate MAPA=20       # misión real: 20 (M1), 21 (M2) o 22 (M3)
make banco-rescate         # compara la navegación de las partes 2 y 3 en mapas grandes
```

`LanzadorRescate` termina con código 0 solo si DBA Lab confirma la entrega. El M3 dura unas 3 horas: hace falta el equipo enchufado y sin suspender, la VPN conectada y ningún otro run abierto con el mismo token.

| Mapa | Run | Estado final | Movimientos |
|---|---|---|---|
| M1 (reto 20) | 5329 | `SUCCEEDED` / `RESCUE_DELIVERED` | entre 300 y 400 |
| M2 (reto 21) | 5330 | `SUCCEEDED` / `RESCUE_DELIVERED` | ≈ 4.750 |
| M3 (reto 22) | 5331 | `SUCCEEDED` / `RESCUE_DELIVERED` | ≈ 48.750 |

---

## Estado del proyecto

- [x] Paquete `base`, común a las tres partes
- [x] Termostato resuelto (runs 368, 382 y 1686) y defendido
- [x] Grid: los 19 retos resueltos con `PoliticaGridV2`
- [x] Rescate: M1, M2 y M3 resueltos con `PoliticaGridMemoria`
- [ ] Defensa y vídeo de la práctica 3 (viernes 18/12/2026)

### Interfaz Swing de Grid

Ejecutar `src/lanzadores/LanzadorGrid.java` con **Run File (Mayús+F6)**. Al arrancar el propio agente pregunta si se quiere **Ventana Swing** o **Consola**. Cerrar ese selector cancela sin iniciar un run. Requiere JDK 25, las dependencias locales, config.properties y conexión UGR/VPN. Run Project sigue configurado para Termostato.

El lanzador crea un único `AgenteGrid` con argumentos `null`. El agente pregunta el tipo de interfaz en setup y crea la presentación elegida en iniciar mediante `FabricaPresentacionGrid`; después construye el entorno y su política. El entorno recibe esa presentación mediante un constructor Java ordinario, no por argumentos de JADE. El agente no importa componentes Swing; la fábrica encapsula su construcción. No hay registros globales ni referencias recibidas mediante getArguments. El intercambio de percepciones y resultados reutiliza `Visualizador`.

- **Reiniciar:** solicita detener el run, espera su cierre y vuelve a descubrir/seleccionar nivel. El mismo agente permanece disponible; se reinician el estado de la política, sensores y mapa para el siguiente run. Cancelar la selección deja la ventana disponible.
- **Finalizar / X:** solicita salir, cierra el run y la ventana. El lanzador observa la terminación del agente y cierra la plataforma desde un hilo externo. Una petición ya en curso puede terminar antes de la parada.
- Si falla el cierre, se bloquean los reinicios y se permite Finalizar mostrando el aviso correspondiente.

El controlador coordina el estado de la ejecución y las solicitudes de reinicio y salida. No crea agentes ni posee referencias a JADE. La selección, las peticiones HTTP y la espera de órdenes se realizan en el hilo del agente; los componentes Swing se actualizan en el EDT. Se conserva `VisualizadorGridCli`, que ejecuta un único run y respeta `DBA_CHALLENGE_ID`. Se puede omitir el selector con `-Ddba.grid.ui=cli` o `-Ddba.grid.ui=swing`. Sin entorno gráfico se utiliza consola. Reiniciar en la ventana vuelve a elegir nivel, manteniendo el tipo de interfaz seleccionado al arrancar.

Colores: oscuro para desconocido, claro para libre y rojo oscuro (`#8B2635`) para muro/borde. El agente es un círculo verde y el objetivo un contorno naranja. La escala se adapta al mapa/ventana y la energía se identifica como última percepción.

```sh
java -Ddba.jade.port=11099 -cp build/classes:lib/jade.jar:lib/gson-2.15.0.jar lanzadores.LanzadorGrid
```

El puerto es opcional (1099 por defecto). Las políticas de navegación conservan la implementación de main.

Pruebas locales: `test/grid/vista/MapaExploradoPrueba.java` verifica y renderiza el mapa con datos simulados; `test/grid/control/ControladorGridPrueba.java` comprueba el bucle y el entorno con reinicio, cancelación, cierre fallido y salida inicial. No necesitan VPN ni credenciales. `ArranqueSinArgumentosPrueba` valida el lanzador, el agente real y la salida de JADE frente a un servidor HTTP local: debe ejecutarse en un directorio temporal vacío, como proceso separado, para proteger la configuración personal.


### Organización del código de la interfaz

El flujo de arranque es `LanzadorGrid → AgenteGrid → FabricaPresentacionGrid`. El agente construye su entorno y su bucle; la fábrica reúne la vista elegida y, en Swing, su controlador.

| Clase | Responsabilidad |
| --- | --- |
| `ControladorGrid` | Recibir Reiniciar/Finalizar y coordinar la espera entre ejecuciones. |
| `BucleAgenticoGrid` | Coordinar navegación, parada y reinicio entre ejecuciones. |
| `EntornoGrid` | Descubrir retos, comunicarse con DBA Lab y emitir eventos mediante `Visualizador`. |
| `VisualizadorGridSwing` | Presentar eventos y delegar los botones mediante dos acciones `Runnable`. |
| `MapaExplorado` | Guardar las celdas percibidas y los desplazamientos confirmados. |
| `PanelMapa` | Dibujar esa información y adaptar la escala a los límites del mapa. |

El controlador tiene cinco estados: `PREPARANDO`, `EJECUTANDO`, `ESPERANDO`, `BLOQUEADO` y `SALIENDO`. Un reinicio pasa a PREPARANDO; el bucle detiene y cierra el run antes de seleccionar otro. Cancelar la selección vuelve a ESPERANDO. Un cierre fallido pasa a BLOQUEADO y solo permite salir. Finalizar pasa a SALIENDO y despierta cualquier espera.

Los métodos sincronizados protegen el estado que comparten los botones y el agente. `esperarInicio()` usa `wait()`, que libera el bloqueo mientras el agente espera; Swing sigue atendiendo eventos. Las actualizaciones visuales se encolan en el EDT. Solo los diálogos y el cierre de ventana necesitan esperar un resultado y comparten el método `consultarEnEdt()`.

En modo gráfico, `terminarEjecucion()` centraliza el cierre del run y la notificación final; repetir la llamada no vuelve a notificar el mismo run. La vista recibe datos y eventos, sin referencias al agente, a la política o al cliente HTTP. Los comentarios del código explican estas decisiones y las precauciones de cierre.


### Organización común y comprobaciones locales

`base` contiene los contratos y el ciclo compartido. `Agente` crea los componentes e inicia el run; `BucleAgentico` ejecuta percepción, decisión y acción. Su implementación comprueba la actividad antes y después de cada paso. Termostato la utiliza directamente; Grid especializa la comprobación de llegada y el tratamiento de las paradas de navegación.

`Entorno` descubre y selecciona retos compatibles. Los entornos concretos validan capacidades y traducen sensores y acciones. `ClienteHttpDba` reúne cabeceras, envío y validación de respuestas: un fallo se comunica al llamador, sin repetir automáticamente una petición con efectos. Cada entorno carga la configuración una vez; el archivo tiene prioridad sobre las variables de entorno.

La política inicial V1 se conserva en `test/grid` para compararla con V2, la política que usa Grid. La limpieza mantiene sus diferencias: el orden cardinal de V1, el eje dominante y la inercia de V2, las condiciones de salida del muro y la memoria de ciclos. En V1 el cambio de mano se limita a una vez por ejecución; en V2 se restablece al iniciar o abandonar un rodeo. Esta revisión conserva ese comportamiento.

Desde la raíz, con JDK 25 y Ant disponibles:

```sh
ant clean pruebas-locales
```

También está disponible `make test`. En NetBeans, las clases de prueba con `main` pueden abrirse y ejecutarse con **Run File (Mayús+F6)**; `ArranqueSinArgumentosPrueba` se ejecuta mediante el objetivo de Ant, que prepara su directorio aislado.

El objetivo `pruebas-locales` compila y ejecuta:

- Configuración y protocolo HTTP frente a un servidor local: descubrimiento, cuerpos, lecturas, rechazos, cierre y errores.
- Decisiones del termostato, ciclo hasta SUCCEEDED y rechazo de capacidades incompletas antes de crear un run.
- Políticas V1/V2 en mapas sintéticos, con ciclos y energía agotada.
- Resumen del recorrido CLI: cuenta movimientos APPLIED, incluidas revisitas y llegada; excluye lecturas y rechazos.
- Reinicio, cancelación, cierre fallido y salida del controlador de Grid.
- Memoria y render del mapa Swing, con imágenes en `build/preview-grid/`.
- Política con memoria: recorridos, memoria entre destinos, energía y destino encerrado.
- Misión de rescate completa con los cuatro agentes, recuperación ante cortes de red y lecturas del buscador.
- Arranque y terminación del lanzador y agente JADE reales contra un servidor simulado, en un proceso y directorio temporales.

Estas pruebas usan credenciales ficticias y no acceden a DBA Lab. La comprobación de la ventana interactiva y los 18 mapas oficiales se realiza por separado.


El ciclo de Grid se concentra en `BucleAgenticoGrid`: antes de cada paso comprueba la parada, la actividad y la llegada al objetivo; al terminar un run, lo cierra y espera Reiniciar o Finalizar. Extiende directamente `BucleAgentico`, sin una segunda subclase de aplicación. La separación entre vista, controlador y agente se conserva.


La longitud del recorrido en consola cuenta las acciones confirmadas como `APPLIED` durante el run. El contador empieza en cero en `mostrarInicio()` y aumenta en `mostrarAccion()`, aunque la acción sea la que alcanza el objetivo y no haya otra percepción. El conjunto `rastro` conserva su función de dibujar las celdas visitadas. Las lecturas y las acciones `REJECTED` no aumentan la longitud.
