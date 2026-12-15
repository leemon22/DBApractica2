# Variables de configuración
JC = javac
JVM = java
ANT ?= ant
ENCODING = UTF-8

SRC_DIR = src
BIN_DIR = build/classes
LIB_DIR = lib

CLASSPATH = $(BIN_DIR):$(LIB_DIR)/*
SOURCES = $(shell find $(SRC_DIR) -name "*.java")

.PHONY: all compile clean run-termostato termostato run-grid grid rescate rescate-simulado banco-rescate test help

all: compile

# Compilación de todas las fuentes Java
compile:
	@mkdir -p $(BIN_DIR)
	$(JC) -encoding $(ENCODING) -cp "$(LIB_DIR)/*" -d $(BIN_DIR) $(SOURCES)

# Limpieza de archivos compilados
clean:
	rm -rf build dist

# Ejecutar el lanzador del agente Termostato
run-termostato termostato: compile
	$(JVM) -cp "$(CLASSPATH)" lanzadores.LanzadorTermostato

# Ejecutar el lanzador del agente Grid
run-grid grid: compile
	$(JVM) -cp "$(CLASSPATH)" lanzadores.LanzadorGrid

# Misión de rescate en DBA Lab. Uso: make rescate MAPA=20
MAPA ?= 20
rescate: compile
	$(JVM) -Dstdout.encoding=UTF-8 -cp "$(CLASSPATH)" lanzadores.LanzadorRescate $(MAPA)

# Los cuatro agentes del rescate contra un DBA Lab en memoria (sin VPN ni token)
rescate-simulado:
	@mkdir -p build/simulado
	$(JC) -encoding $(ENCODING) -cp "$(LIB_DIR)/*" -d build/simulado $(SOURCES) $(shell find test/rescate -name "*.java")
	$(JVM) -Dstdout.encoding=UTF-8 -cp "build/simulado:$(LIB_DIR)/*" rescate.ProtocoloRescatePrueba

# Navegación del rescate en mapas grandes (9 destinos), V2 frente a la política con memoria.
# Uso: make banco-rescate LADO=1000 MAPAS=3   (LADO=10000 tarda varios minutos)
LADO ?= 1000
MAPAS ?= 3
banco-rescate:
	@mkdir -p build/banco
	$(JC) -encoding $(ENCODING) -cp "$(LIB_DIR)/*" -d build/banco $(SOURCES) test/grid/BancoRescateGrid.java
	$(JVM) -Xmx6g -cp "build/banco:$(LIB_DIR)/*" grid.BancoRescateGrid $(LADO) $(MAPAS)

# Pruebas aisladas, sin acceso a DBA Lab
test:
	$(ANT) pruebas-locales

# Ayuda rápida
help:
	@echo "Opciones disponibles en el Makefile:"
	@echo "  make compile         - Compila todo el código fuente en $(BIN_DIR)"
	@echo "  make termostato      - Compila y arranca el agente Termostato"
	@echo "  make grid            - Compila y arranca el agente Grid"
	@echo "  make rescate-simulado - Misión de rescate completa sin DBA Lab"
	@echo "  make banco-rescate   - Compara la navegación en mapas de 1.000 (LADO=10000 para el M3)"
	@echo "  make test            - Ejecuta todas las pruebas locales sin VPN"
	@echo "  make clean           - Elimina los binarios compilados"
	@echo "  make help            - Muestra este mensaje de ayuda"
