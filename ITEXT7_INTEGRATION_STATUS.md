# iText7 Integration - Estado del Proyecto

**Fecha:** 16 de Octubre de 2025
**Objetivo:** Integrar iText7 como fallback robusto para PDFBox en la app ReaderChunks Android

---

## Resumen de la Funcionalidad

### Sistema Híbrido PDFBox + iText7

La app ahora cuenta con un sistema híbrido de extracción de texto de PDFs:

1. **PDFBox (primario)**: Se intenta primero por ser más rápido y eficiente
2. **iText7 (fallback)**: Si PDFBox falla o no encuentra contenido, automáticamente se usa iText7

### Características Implementadas

- ✅ Extracción de texto con iText7 usando `setUnethicalReading(true)` para PDFs dañados
- ✅ Extracción de imágenes del PDF a carpeta `books/{hash}/images/`
- ✅ Generación de marcadores de imagen en formato `[IMG:hash:descripción]`
- ✅ Formato correcto con párrafos separados por dobles saltos de línea (`\n\n`)
- ✅ Sistema de logging de debug (`DebugLogger`) para troubleshooting
- ✅ Fallback automático en múltiples puntos de fallo

---

## Archivos Creados/Modificados

### Nuevos Archivos

1. **`IText7TextExtractorImpl.java`** (NUEVO)
   - Implementa `TextExtractor` interface
   - Usa iText7 para extracción robusta de PDFs problemáticos
   - Extrae imágenes y genera marcadores
   - Formato: párrafos separados por `\n\n` (requerido por `SentenceSegmenter`)

2. **`TestAndroidFlow.java`** (MODIFICADO)
   - Prueba de consola que simula el flujo exacto de Android
   - Procesa `pdfconimagenes.pdf` (523 páginas)
   - Genera archivo de texto con formato correcto
   - Extrae imágenes a carpeta

### Archivos Modificados

1. **`PDFTextExtractorImpl.java`**
   - Agregado fallback a iText7 en 2 puntos:
     - Cuando PDFBox no puede cargar el PDF
     - Cuando PDFBox no encuentra texto ni imágenes
   - Logging extensivo para debugging

2. **`build.gradle`**
   - Agregada dependencia iText7:
   ```gradle
   implementation('com.itextpdf:itext7-core:7.2.5') {
       exclude group: 'org.bouncycastle'
   }
   ```
   - BouncyCastle excluido para evitar conflictos (PDFBox ya lo incluye)

3. **`SentenceReaderActivity.java`**
   - Agregado logging extensivo en `loadBook()` y `updateDisplay()`
   - Mejorado manejo de errores en carga de imágenes
   - Agregado manejo de marcadores de imagen `[IMG:hash:desc]`

4. **`BookCacheManager.java`**
   - Agregado debug logging en procesamiento de libros

5. **`BufferManager.java`**
   - Agregado debug logging en inicialización

6. **`MainActivity.java`**
   - Inicialización de `DebugLogger.init(context)` en `onCreate()`
   - Implementado método `showDebugLogsDialog()` para ver logs desde pantalla principal

7. **`SettingsDialogManager.java`**
   - Descomentada categoría DEBUG_LOGS
   - Conectado listener para abrir diálogo de logs

---

## Problemas Resueltos

### ✅ 1. Compilación de Android APK con iText7
**Problema:** Conflictos de dependencias con BouncyCastle
**Solución:** Excluir `org.bouncycastle` de iText7 en `build.gradle`

### ✅ 2. Formato de Texto Incorrecto
**Problema:** `SentenceSegmenter` esperaba `\n\n` pero se generaba con `\n`
**Contexto:** `SentenceSegmenter.java` usa `split("\\n\\s*\\n")` para separar párrafos
**Solución:** Modificar `IText7TextExtractorImpl` para usar dobles saltos de línea entre párrafos

### ✅ 3. Headers de Página en Output
**Problema:** El texto tenía `=== Página X ===` que interferían con la segmentación
**Solución:** Generar output limpio, solo párrafos y marcadores de imagen

### ✅ 4. Sistema de Debug Logs No Funcionaba
**Problema:**
- `DebugLogger` no estaba inicializado
- Botón de debug logs no abría diálogo desde MainActivity

**Solución:**
- Agregar `DebugLogger.init(context)` en `MainActivity.onCreate()`
- Implementar `showDebugLogsDialog()` en MainActivity
- Conectar listener en `SettingsDialogManager`

### ✅ 5. Detección del Problema de Crash
**Problema:** App crasheaba al abrir libro procesado con iText7
**Solución:** Logs extensivos revelaron que el crash ocurría en `processImageMarkers()`

---

## Problemas Resueltos (ACTUALIZACIÓN 16 Oct 2025 - 19:30)

### ✅ 1. Crash al Cargar Imágenes - SOLUCIONADO

**Síntomas Originales:**
- Libro se procesa correctamente (126 párrafos detectados)
- App crashea inmediatamente al intentar abrir el libro
- Primera oración es un marcador de imagen: `[IMG:a5b6da1275b9001a46babe22aee978d8:Imagen de la página 1]`

**Debug Logs Revelaron:**
```
[19:10:42] SentenceReaderActivity: Sentence preview: [IMG:a5b6da1275b9001a46babe22aee978d8:Imagen de la página 1]
[19:10:42] SentenceReaderActivity: Processing image markers for sentence...
[19:10:42] SentenceReaderActivity: Clearing images, container has 1 children
[19:10:42] SentenceReaderActivity: Images cleared, container now has 1 children
[CRASH - nunca llega al log "Adding image to container..."]
```

**Causa Real Identificada:**
El crash ocurría en `processImageMarkers()` **ANTES** de llamar a `addImageToContainer()`. El problema era una **expresión regular extremadamente compleja** que fallaba:

```java
// CÓDIGO ANTERIOR (FALLABA):
String[] markers = text.split("(?<!\\[IMG:[^\\]]*)(?=\\[IMG:)|(?<=\\])(?![^\\[]*\\])");
```

Esta regex causaba crashes o resultados impredecibles al intentar parsear marcadores de imagen.

**Solución Implementada:**
1. **Reescritura completa de `processImageMarkers()`**:
   - Eliminada la regex compleja completamente
   - Implementado procesamiento manual simple usando `indexOf()` para encontrar marcadores
   - Parsing directo de `[IMG:hash:description]` sin regex

2. **Mejoras adicionales**:
   - Logging extensivo en cada paso del procesamiento
   - Try-catch robusto que retorna texto original si falla
   - Manejo de marcadores malformados
   - Validación de índices antes de usar `substring()`

3. **Código nuevo (SentenceReaderActivity.java líneas 671-743)**:
   ```java
   private String processImageMarkers(String text) {
       // Procesamiento manual simple sin regex complejas
       // Ver código completo en SentenceReaderActivity.java:671
   }
   ```

**Estado:** ✅ SOLUCIONADO - App ya no crashea

**Nuevo problema identificado:**
Las imágenes no se visualizan aunque la app ya no crashea. Necesitamos debug logs completos para determinar si:
- Las imágenes se guardaron correctamente durante el procesamiento del PDF
- Los archivos existen en el filesystem
- Hay errores de decodificación de bitmap

**Próximo paso:** Analizar logs de debug completos del dispositivo

### ⚠️ 2. Imágenes Posiblemente No Están en la Ubicación Correcta

**Contexto:**
- iText7 extrae imágenes en Android a: `/data/data/com.leandromg.readerchunks/files/books/{bookHash}/images/{imageHash}.jpg`
- El hash del libro se genera en base al URI del PDF
- El hash de la imagen se genera en base al nombre/página

**Posible Problema:**
- El hash del libro generado durante el procesamiento podría no coincidir con el hash usado al cargar
- Las imágenes podrían no estar guardándose correctamente en Android

**Siguiente Paso:**
Una vez que el crash esté resuelto, verificar con logs si:
1. Las imágenes se están guardando durante el procesamiento
2. La ruta calculada al cargar coincide con donde se guardaron
3. Los archivos de imagen realmente existen en el filesystem de Android

---

## Pruebas Realizadas

### ✅ Prueba de Consola (TestAndroidFlow.java)

**Comando:**
```bash
java -cp ".;kernel-7.2.5.jar;io-7.2.5.jar;layout-7.2.5.jar;commons-7.2.5.jar;slf4j-api.jar" TestAndroidFlow
```

**Resultado:**
- ✅ PDF procesado exitosamente (523 páginas)
- ✅ Extracción de 100 páginas completada
- ✅ 16 imágenes extraídas a carpeta `android_flow_images/`
- ✅ 128 párrafos generados (16 imágenes + 112 bloques de texto)
- ✅ 267,865 caracteres en total
- ✅ Formato correcto con `\n\n` entre párrafos

**Output de Prueba:**
```
[IMG:a5b6da1275b9001a46babe22aee978d8:Imagen de la página 1]

Ross and Wilson
Anatomy
&
Physiology
in Health and Illness
12th Edition

For Elsevier:
Content Strategist: Mairi McCubbin
...
```

### ⚠️ Prueba en Android (En Progreso)

**Estado Actual:**
- ✅ APK compila correctamente
- ✅ Libro se procesa (126 párrafos)
- ✅ Debug logs funcionan desde MainActivity
- ⚠️ App crashea al abrir libro (fix implementado, pendiente de prueba)

---

## Próximos Pasos

### Inmediatos (Debugging del Crash)

1. **Probar último APK** con fixes de `addView()`
2. **Revisar debug logs** para confirmar que el crash está resuelto
3. **Verificar que las imágenes se muestren** (o al menos los placeholders)

### Una Vez Resuelto el Crash

1. **Verificar extracción de imágenes en Android:**
   - Agregar logs en `IText7TextExtractorImpl.extractImages()`
   - Verificar que las imágenes se guarden correctamente
   - Confirmar rutas y permisos de filesystem

2. **Verificar carga de imágenes:**
   - Logs en `addImageToContainer()` mostrando ruta calculada
   - Verificar que `imageFile.exists()` sea true
   - Si no existen, debuggear el mismatch de hashes

3. **Testing completo:**
   - Navegar entre oraciones/párrafos
   - Verificar que las imágenes se muestren correctamente
   - Verificar que el zoom de imágenes funcione
   - Probar con diferentes PDFs (con y sin imágenes)

### Mejoras Futuras

1. **Optimización de imágenes:**
   - Comprimir imágenes grandes
   - Implementar carga lazy de bitmaps
   - Cache de imágenes en memoria

2. **Manejo de errores más robusto:**
   - Mensaje al usuario si iText7 también falla
   - Opción de reportar PDFs problemáticos
   - Fallback a "solo texto" si las imágenes fallan

3. **Testing:**
   - Unit tests para formato de texto
   - Integration tests para el flujo completo
   - Tests con PDFs de diferentes tipos (escaneados, nativos, dañados, etc.)

---

## Información Técnica Clave

### Formato de Texto Requerido

El `SentenceSegmenter.java` espera:
```java
// Párrafos separados por líneas vacías (dobles saltos de línea)
String[] blocks = text.split("\\n\\s*\\n");
```

Por lo tanto, el formato debe ser:
```
párrafo1

párrafo2

[IMG:hash:descripción]

párrafo3
```

### Formato de Marcadores de Imagen

```
[IMG:a5b6da1275b9001a46babe22aee978d8:Imagen de la página 1]
```

Estructura:
- `[IMG:` - Prefijo
- `hash` - MD5 hash único de la imagen
- `:` - Separador
- `descripción` - Texto alternativo
- `]` - Sufijo

### Estructura de Directorios

```
/data/data/com.leandromg.readerchunks/files/
└── books/
    └── {bookHash}/          # MD5 del URI del libro
        ├── content.txt      # Texto procesado con marcadores
        ├── meta.json        # Metadatos del libro
        └── images/          # Imágenes extraídas
            ├── {imageHash1}.jpg
            ├── {imageHash2}.jpg
            └── ...
```

### Dependencias

```gradle
// PDFBox para Android (primario)
implementation 'com.tom-roush.pdfbox:pdfbox-android:2.0.27.0'

// iText7 (fallback)
implementation('com.itextpdf:itext7-core:7.2.5') {
    exclude group: 'org.bouncycastle'  // Evitar conflicto con PDFBox
}
```

---

## Notas Importantes

1. **No Cambiar Formato de Texto:** El doble salto de línea (`\n\n`) es CRÍTICO - es lo que espera el `SentenceSegmenter` que ya existía y funcionaba antes. NO es algo nuevo que introdujimos.

2. **Todo lo Sin Commitear es Nuevo:** Según el usuario, todo lo que está sin commitear es parte de esta funcionalidad que nunca terminó de funcionar. El código que funcionaba está en el commit `7803fff`.

3. **Retrocompatibilidad:** NO hay retrocompatibilidad implementada. Si un libro fue procesado con el formato viejo, hay que borrarlo y reprocesarlo.

4. **iText7 en Android:** Funciona bien, pero algunos formatos de imagen pueden no ser soportados (ej: `/Indexed` color space). En estos casos se muestra placeholder.

---

## Comandos Útiles

### Compilar APK
```bash
cd android
./gradlew.bat assembleDebug
```

### Ejecutar Prueba de Consola
```bash
javac -cp "kernel-7.2.5.jar;io-7.2.5.jar;layout-7.2.5.jar;commons-7.2.5.jar;slf4j-api.jar" TestAndroidFlow.java
java -cp ".;kernel-7.2.5.jar;io-7.2.5.jar;layout-7.2.5.jar;commons-7.2.5.jar;slf4j-api.jar" TestAndroidFlow
```

### Ver Debug Logs en Android
Settings → 🐛 Registros de debug

---

## Contacto y Referencias

- **PDF de Prueba:** `pdfconimagenes.pdf` (523 páginas, Ross and Wilson Anatomy & Physiology)
- **Última Build Exitosa:** `android/app/build/outputs/apk/debug/app-debug.apk`
- **Commit Base (Funcional):** `7803fff 100% book`
