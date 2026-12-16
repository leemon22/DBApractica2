# Memoria de la práctica 3: misión de rescate

Diseño Basado en Agentes (UGR) · Curso 2026/2027

## 1. Solución

Cuatro agentes JADE se coordinan con mensajes FIPA ACL para recoger a ocho renos y llevarlos a la cabaña de Santa.

| Agente | Qué hace | DBA Lab |
| --- | --- | --- |
| Santa | Busca voluntario, crea el run, valida al candidato y comprueba la entrega | Rol `SANTA` |
| Buscador | Se ofrece, pide los destinos, recorre el mapa y declara la entrega | Rol `PRINCIPAL` |
| Rudolph | Da los destinos de uno en uno y confirma cada recogida | Rol `RUDOLPH` |
| Elfo | Traduce los mensajes entre Santa y el buscador | No se conecta |

Cada agente tiene un único comportamiento, escrito como una máquina de estados. Un método por estado hace una sola cosa y decide el siguiente.

## 2. Diagrama de secuencia

![Diagrama de secuencia](diagrama-secuencia.png)

## 3. Decisiones de comunicación

- **Contract Net entre Santa y el buscador.** La misión es una tarea que se ofrece, se solicita y se adjudica: `CFP`, `PROPOSE` y `ACCEPT_PROPOSAL` o `REJECT_PROPOSAL`. El resultado se comunica en la misma conversación con `INFORM` o `FAILURE`.
- **CFP solo al buscador.** Es el único voluntario posible. Si el sorteo lo rechaza, Santa abre otra conversación, con otro CFP y otro run, hasta 20 veces.
- **Request con Rudolph.** El buscador le pide que lo guíe en un run. Rudolph se compromete con `AGREE` y contesta con `INFORM`. Cada llegada es un `INFORM`, porque el buscador comunica un hecho, y Rudolph responde con el destino siguiente.
- **Request con el elfo.** Cada traducción es una conversación corta: `REQUEST` e `INFORM`. No hay `AGREE` porque la respuesta es inmediata.
- **Mensajes nuevos y respuestas.** El primer mensaje de una conversación fija destinatario, performativa, protocolo y `conversation-id`. Todos los demás se crean con `createReply()`.
- **Esperas filtradas.** Cada agente espera mensajes de un emisor y de una conversación concretos, y comprueba la performativa. Si no es la que toca, contesta `NOT_UNDERSTOOD`.
- **Solo Santa cierra el run.** Lo ha creado ella. Si el buscador no puede seguir, se lo comunica con `FAILURE`.

El detalle de las conversaciones y de los errores está en [protocolo.md](protocolo.md).

## 4. Navegación

La política de la práctica 2 (Bug0) decide solo con los muros que toca en cada momento. En el mapa de 10.000 × 10.000 pasó una hora rodeando un muro sin llegar al primer reno. Por eso el buscador usa ahora `PoliticaGridMemoria`, que recuerda lo percibido:

1. **Recordar.** Anota en `MapaConocido` los muros que indican los bumpers.
2. **Planificar.** Si no hay plan, o un muro lo corta, calcula con A* la ruta más corta. Lo que no ha visto lo supone libre.
3. **Avanzar.** Da el siguiente paso del plan.

- **Por qué no se queda en bucle:** cada plan evita todos los muros conocidos, así que no repite un camino que ya sabe cortado.
- **Por qué la ruta es la más corta con lo que se sabe:** la heurística, la distancia Manhattan, nunca supera la distancia real.
- **Cómo se abarata replanificar:** tras cada búsqueda, las celdas exploradas aprenden una distancia mínima más precisa. Si la ruta cuesta 30 pasos y una celda está a 10 del origen, desde ella faltan al menos 20. La siguiente búsqueda no repite esa zona.
- **Qué se conserva entre destinos:** el mapa. El plan y lo aprendido sobre distancias se descartan, porque dependen del destino.
- **Energía:** el buscador no gasta la última unidad, porque el run terminaría antes de la entrega.

## 5. Conexión con DBA Lab

- **Pocas peticiones.** La posición y la energía se calculan en local tras cada movimiento, y los bumpers solo se leen en celdas nuevas. La posición oficial se confirma al llegar a cada destino.
- **Cortes de red.** Una lectura se puede repetir. Una acción no, porque podría aplicarse dos veces: antes se consulta la última acción registrada y solo se reenvía si no consta.
- **Pausa.** El bucle de navegación espera 50 ms por paso para no saturar el laboratorio.

## 6. Resultados

| Mapa | Run | Resultado | Movimientos | Duración |
| --- | --- | --- | --- | --- |
| M1 (reto 20) | 5275 | `SUCCEEDED` / `RESCUE_DELIVERED` | entre 300 y 400 | 1 min |
| M2 (reto 21) | 5276 | `SUCCEEDED` / `RESCUE_DELIVERED` | ≈ 4.750 | 12 min |
| M3 (reto 22) | 5029 | `SUCCEEDED` / `RESCUE_DELIVERED` | ≈ 48.750 | 2 h 54 min |

Los tres runs son anteriores a la simplificación del código de la navegación (16/12/2026). Se comprobó en simulación que la versión simplificada elige los mismos movimientos, paso a paso, en laberintos de 100, 1.000 y 10.000 celdas de lado.
