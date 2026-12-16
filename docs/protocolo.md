# Protocolo de comunicación del rescate

![Diagrama de secuencia](diagrama-secuencia.svg)

## Conversaciones

| conversation-id | Agentes | Protocolo FIPA | Duración |
| --- | --- | --- | --- |
| `mision-n` | Santa y buscador | Contract Net | Del CFP a `HoHoHo!`. Una por candidatura |
| `traduccion-n` | Buscador y elfo | Request | Una por texto traducido |
| `destinos-n` | Buscador y Rudolph | Request | Del `runId` a la cabaña |

El primer mensaje de cada conversación fija destinatario, performativa, protocolo y `conversation-id`. Todos los demás se crean con `createReply()`. Cada espera filtra por emisor, y por conversación una vez iniciada.

## Decisiones

- **CFP solo al buscador.** Es el único voluntario posible. Si el sorteo lo rechaza, Santa abre otra conversación con otro CFP y otro run.
- **La entrega cierra el Contract Net.** El buscador declara la entrega con `INFORM`, respondiendo al `ACCEPT_PROPOSAL`. Así toda la misión con Santa es una sola conversación.
- **Rudolph: `AGREE` y después `INFORM`.** Rudolph acepta el encargo y luego da el primer destino. Las llegadas son `INFORM` porque el buscador comunica un hecho, y Rudolph contesta con el destino siguiente.
- **Rudolph comprueba el reno antes de confirmar.** Un `CONFIRM` equivocado haría fracasar el run.
- **El buscador no toca DBA Lab antes del `runId`.** Leer un sensor antes de la validación cierra el run.
- **Llegada confirmada con el sensor de posición.** Solo se avisa a Rudolph cuando la posición oficial coincide con el destino.

## Errores

| Situación | Respuesta |
| --- | --- |
| Mensaje con una performativa que no toca, o texto que el elfo o Santa no reconocen | `NOT_UNDERSTOOD` |
| Rudolph recibe una petición sin `runId` | `REFUSE` |
| DBA Lab rechaza una operación de Rudolph | `FAILURE` con el motivo |
| El buscador no puede seguir | `FAILURE` a Santa, que cierra el run si sigue abierto |
| La entrega no es válida | `FAILURE` de Santa, en finlandés |

## Conexión con DBA Lab

Cada agente crea su propia conexión al arrancar, sin recibir argumentos. `LaboratorioDba` y `EntornoBuscadorDba` conectan los agentes con DBA Lab. Si se pierde la respuesta de una acción, `ClienteRescate` consulta `GET actions/last` y solo la repite si no quedó registrada. Se lanza con `make rescate MAPA=20`.
