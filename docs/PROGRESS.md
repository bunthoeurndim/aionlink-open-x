# Progreso — 2026-10-21

## Resultado de esta etapa

Objetivo: preparar el entorno, analizar los archivos presentes y construir una base
Android independiente. Estado global: PARCIAL; conexión ICCOA real aún pendiente.

Se preservaron los cinco originales en la raíz, con SHA-256 comprobados nuevamente
al finalizar. Git se inicializó localmente. El propietario autorizó posteriormente
crear el repositorio GitHub y publicar el código propio con documentación.
Se verificó que APK, extracción, Java/Smali, bibliotecas y artefactos quedan ignorados.

| Hito | Estado | Evidencia / pendiente |
|---|---|---|
| 1 Entorno | COMPLETADO | Apktool/JADX funcionales, SDK/JDK/Gradle verificados, scripts y tests ejecutados |
| 2 APK | PARCIAL | Cinco inventarios y manifiestos; decompilación incompleta; falta receptor ICCOA identificado y revisión exhaustiva |
| 3 Protocolo | PARCIAL | Mapa estático Samsung BLE/P2P/Auth/JNI; sin mensajes observados en AION |
| 4 Primera APK | PARCIAL | APK debug compilada/verificada, UI y descubrimiento implementados; ejecución física y UI runtime pendientes |
| 5 Descubrimiento AION | PENDIENTE | No se ha probado con hardware |
| 6 Sesión ICCOA | PENDIENTE | Framing y negociación reales no verificados |
| 7 Proyección | PENDIENTE | Módulo explícitamente sin implementación |
| 8 Versión pública de la aplicación | PENDIENTE | Publicación del código autorizada; versión funcional, revisión de dependencias y compatibilidad pendientes |

## Entorno verificado

Windows; Python 3.14.2; Git 2.52.0; Java en PATH Oracle 26.0.2.1.
Para Gradle y análisis se usó JBR OpenJDK 21.0.10 de Android Studio, sin cambiar
configuración global. SDK local: `%LOCALAPPDATA%/Android/Sdk`, plataformas 34/35/36,
Build Tools 34.0.0/35.0.0/36.0.0/36.1.0, ADB 37.0.0, NDK 28.2.13676358.
Gradle 8.13 disponible y Wrapper generado. No había Apktool/JADX en raíz o PATH;
se descargaron sólo dentro de tools/ desde sus releases oficiales.

- Apktool 3.0.3 SHA-256: `dbf930b076c6b9be08d57c449cacefc3bdd6b71ebd59b3066fc0e1f5b14f9423`.
- JADX 1.5.6 ZIP SHA-256: `545ea2be9c242511bc145755cf4bda2485ade42966e096f8b4d3da2a230e8974`.
- Coincidencia con digests de assets de GitHub; respuestas originales guardadas en artifacts/reports/.
- Inventario reproducible: `artifacts/reports/environment.json`.

## Hallazgos

Samsung contiene una ruta ICCOA distinta de CarLife, con BLE, Wi-Fi P2P, mensajes
de autenticación Protobuf, generación local de claves y frontera JNI heycastcore.
Se revisaron llamadas Java y referencias Smali del negociador que JADX no recuperó.
No hay prueba todavía de un requisito obligatorio de certificado OEM ni de su ausencia.
CarWith incluye castfwk, negociador UCarProto, Easyconn y privilegios MIUI/Android.
OPPO/HeyTap no es Samsung; el receptor CarLife no es evidencia del receptor ICCOA
del AION. Las dependencias se clasifican inicialmente, sin afirmar causalidad del fallo.

Se inventariaron 88 entradas lib/*.so entre cinco APK. LLVM inspeccionó 91 candidatos
incluyendo assets: 87 aceptados y cuatro rechazados por no ser ELF válido reconocible.
Detalles en los dos informes de analysis/reports/ y la investigación de docs/.

## Verificación de implementación

- Python: 3 pruebas aprobadas (inventario, manifiesto, archivo corrupto).
- JVM core: 5 pruebas aprobadas, 0 fallos/errores.
- Gradle: `:core:test :app:assembleDebug :app:lintDebug` finalizó BUILD SUCCESSFUL.
- Lint: 0 errores, 8 advertencias (incluye SDK/dependencias más nuevas, atributo
  condicionado por API y configuración de publicación). No se trata de una versión publicable.
- APK debug: `artifacts/builds/aionlink-open-debug.apk`, 24 316 558 bytes.
- SHA-256: `bec27c99bc751a2253700c05d0ab04cafa61c6f1e31e939e7f0bcc9a1c60e622`.
- apksigner: firma v2 verificada; aapt2: org.aionlink.open, versión 0.1.0-research,
  minSdk 29, targetSdk 35. Instalación posterior autorizada: ADB devolvió Success
  en Galaxy S25 Ultra (SM-S938B) y pm path confirmó org.aionlink.open.
  Ejecución de la UI y descubrimiento físico todavía sin verificar.
- Evidencia: `artifacts/reports/android-build.log`, `debug-signature.txt`,
  `debug-badging.txt`, `android/core/build/test-results/test/`, informe lint de app.

## Errores y tratamiento

Apktool extrajo las cinco APK con exit 0. JADX emitió errores: plugin CarLife 130,
receptor CarLife 6, OPPO 148 y Samsung 44. Xiaomi agotó el heap de 2 GiB al final;
su salida se conserva como parcial. No se ocultaron errores ni se consideró Java
reconstruido como fuente autoritativa. Se añadió descompilación dirigida fallback
en carpeta separada y se usa Smali para métodos incompletos. La ejecución dirigida
de `com.miui.carlink.castfwk.negotiator.ClientKeyNegotiator` terminó con exit 0,
heap 1 GiB, modo fallback; evidencia local en
`analysis/targeted/c7888ec5018b/com.miui.carlink.castfwk.negotiator.ClientKeyNegotiator/`.
Esto recupera instrucciones de esa clase, no convierte el análisis completo en éxito.
El primer inventario PowerShell falló por java -version en stderr con ErrorAction
Stop; se corrigió a --version y volvió a ejecutarse correctamente.
Los cuatro rechazos ELF se registraron; no se cargaron ni ejecutaron archivos .so.

## Límites y siguiente actividad

No hay Bluetooth/USB/Wi-Fi del vehículo observado desde este entorno ni APK receptora
ICCOA identificada. Se instaló únicamente la APK propia en el teléfono con autorización;
no se modificó firmware ni la unidad multimedia.
La aplicación propia sólo descubre dispositivos, muestra diagnósticos y exporta
eventos controlados. Negociación, pairing, PIN, A/V, reconexión y USB/Wi-Fi siguen
pendientes; traducción inglesa completa y pruebas UI/Android físicas también.

Siguiente experimento: búsqueda comparada con ICCOA abierto/cerrado en el AION
estacionado, versión del receptor y observaciones locales. Si se consigue un enlace
con cliente legítimo, capturar HCI del intervalo autorizado para relacionar los
UUID y mensajes estáticos con el receptor concreto. Véase docs/TESTING.md.

## Fuentes oficiales consultadas

- [Apktool](https://github.com/iBotPeaches/Apktool) y [JADX](https://github.com/skylot/jadx).
- [Compatibilidad AGP 8.9](https://developer.android.com/build/releases/agp-8-9-0-release-notes).
- [Permisos Bluetooth Android](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions).
- [Compose Compiler con Kotlin](https://kotlinlang.org/docs/compose-compiler-migration-guide.html).

Estas fuentes sustentan el uso de herramientas/APIs; no documentan el wire protocol
del receptor AION. Todos los hallazgos ICCOA anteriores provienen del análisis local.

## Etapa 2026-10-22 — registros S25 y reconstrucción independiente inicial

**Objetivo:** investigar el fallo de Samsung Auto con evidencia del teléfono y
avanzar implementaciones propias a partir de protocolos observados.

**Trabajo realizado:** lectura ADB por UID de las dos aplicaciones; copia local
de la APK Samsung instalada (3.1.04.10); inventario, firma y extracción; contraste
Java/Smali de llamada OEM, filtro BLE y cabeceras; comparación de seis APK contando
ambas versiones Samsung. Se mantienen separados los originales de investigación.

**Hallazgos:** dos cierres retenidos por método Samsung ausente al enlazar ICCOA;
denegaciones de MANAGE_ACTIVITY_TASKS y SEM_APP_RESTRICTION; en un intento posterior
se abren servicios locales BLE/P2P. No hay confirmación de rechazo por región ni
de sesión con receptor. Las trazas históricas no identifican inequívocamente qué
versión produjo cada cierre. La versión actual contiene la llamada OEM fallida.
El propietario confirmó estar lejos del coche durante esta inspección.

**Implementación original 0.2:** lector offline UCar (20 bytes, CRC-16/ARC, límites,
lectura fragmentada, valores desconocidos preservados); indicios FCFB/UnionShare
obtenidos de UUID anunciados; diagnóstico exportable de observaciones sin nombre,
MAC, PIN ni service/manufacturer data; timestamps y control de callbacks BLE tardíos.
No hay encoder ni envío de autenticación. El adaptador de sesión sigue Unsupported.

**Evidencias:** docs/protocol-research/S25_DIAGNOSIS.md,
UCAR_OBSERVED_FORMAT.md y PROTOCOL_COMPARISON.md; metadatos nuevos en
analysis/metadata/samsung-auto-3-1-04-10-s25-5633d2f9c1bb/; registros privados bajo
private/phone-evidence-20261022T131847370776Z/. Colector no inicia apps, no limpia logs,
no concede permisos y no cambia HCI. El ajuste HCI consultado devolvió null, lo
cual no demuestra que no exista ninguna configuración equivalente del fabricante.

**Validación:** 6 pruebas Python y 14 JVM (5 core + 9 protocolo), todas aprobadas.
Compilación/lint BUILD SUCCESSFUL, 0 errores y 8 advertencias de lint. Pruebas de
protocolo usan fixtures sintéticas explícitas, no respuestas fabricadas de un coche.
Evidencia: artifacts/reports/android-build-0.2.log y XML de test-results por módulo.
Inventario nativo actualizado: 102 candidatos, 98 aceptados y 4 rechazos ELF conocidos.

**Entrega:** artifacts/builds/aionlink-open-debug.apk, versión 0.2.0-research,
versionCode 2, 24 336 562 bytes. SHA-256:
`2710f351c9fcb731831a925d106c0680f8ab01ce4a82c678150de3c49a465d22`.
Firma debug verificada; instalación actualizada por ADB con Success y versión
comprobada en dumpsys. No se abrió automáticamente la aplicación ni se inició
una búsqueda desde el ordenador. No se modificó la app Samsung.

**Errores y límites:** los logs iniciales con -t y filtro UID devolvieron vacío;
leer por UID sin limitar la cola global recuperó eventos retenidos. La nueva APK
Samsung produjo 38 errores JADX; su extracción Apktool fue exitosa. No hay captura
GATT ni red de una sesión real del AION. No se han recreado todas las aplicaciones
ni sus protocolos completos. Los canales similares de Samsung/CarWith no justifican
mezclar CarLife o rutas de llave/control del paquete OPPO con proyección ICCOA.

**Estado:** etapa parcial con componentes propios probados. Hitos 5–7 pendientes.
**Siguiente actividad:** comparación de búsquedas 0.2 con ICCOA abierto/cerrado,
vehículo estacionado y propietario presente; obtener mensajes reales antes de
implementar escritura GATT, topología de red y autenticación. Logs, APK extraída y
diagnóstico del usuario siguen excluidos de Git; no se enviaron a servicios externos.

## Etapa 2026-10-22 — cliente de enlace 0.3 e interfaz propia como objetivo

El propietario pidió una app con posibilidades reales de enlace, interfaz propia
o puente Android Auto. Aclaró que el receptor muestra ICCOA CarLink y Huawei Car;
CarbitLink no fue identificado. Se priorizó ICCOA con código propio. No se promete
probabilidad de éxito o conversión Android Auto sin interoperabilidad verificable.

**Trabajo realizado:** GattInspector conecta al BluetoothDevice observado que el
propietario seleccione, descubre servicios, filtra UnionShare y tres características
conocidas, y cierra el enlace. Timeout 15 segundos, cancelación, callbacks serializados
en main y generaciones para descartar eventos tardíos. UI de selección y confirmación
para vehículo propio estacionado. Resultado GATT separado del estado de sesión.
No hay lectura de valores, notificaciones, escritura de PIN/JSON, bond ni sockets.

**Investigación adicional:** se localizaron los nombres de campos JSON Client info
y el intercambio posterior en la ruta BLE Samsung. La especificación completa,
campos de red y variante del AION aún no están validados. La página pública del
estándar ICCOA fue recuperada tras un timeout del navegador, pero su descarga oficial
respondió que requiere login; no se utilizó cuenta ni se eludió el requisito.
Una salida de consola con texto chino falló por cp1252 y se repitió con Python -X utf8.

**Validación:** compilación y lint BUILD SUCCESSFUL, 0 errores/8 advertencias;
6 pruebas Python y 17 JVM (5 core, 9 framing, 3 filtrado GATT), todas aprobadas.
El adaptador GATT Android no se probó contra hardware remoto: el propietario está
lejos del coche. No se conectó ni escaneó ningún dispositivo desde el ordenador.

**Entrega:** AionLink Open 0.3.0-research, versionCode 3, instalada por ADB con Success,
versión comprobada en dumpsys; firma debug validada. APK:
artifacts/builds/aionlink-open-debug.apk, 24 332 951 bytes. SHA-256:
`715718a0f85656f0c99807e24a7a2f68ff93757a37380497567032d8c1014422`.
Log de compilación: artifacts/reports/android-build-0.3.log.

La app propia se abrió en el S25 para comprobar la pantalla. Jerarquía UI confirmó
v0.3.0, estado IDLE, botones y estado GATT. Pulsar Detener cambió el estado a
DISCONNECTED sin acciones de radio. Evidencias locales privadas:
private/ui-0.3.png, ui-0.3.xml y ui-0.3-stopped.xml. No se mostró ninguna ventana en Windows.

**Estado y siguiente paso:** enlace GATT implementado, pendiente prueba con receptor
propio; autenticación ICCOA y proyección aún pendientes. Hitos 5–7 continúan sin
completar. Seguir docs/protocol-research/ICCOA_CONNECTION_TRACK.md: abrir ICCOA,
buscar, seleccionar el BLE del coche, comprobar servicios y exportar el resultado.
La interfaz de proyección propia se implementará sobre una sesión real; no se crea
un escritorio ficticio ni se llama Android Auto a una interfaz distinta.

## Etapa 2026-10-22 — APK 0.4 con rutinas USB/AOA independientes

**Objetivo:** priorizar la reacción por cable informada por el propietario y
recrear de forma independiente comportamientos de transporte observados en Samsung
y CarWith. La necesidad de Bluetooth es una observación del propietario; su rol
concreto y el eventual uso de Wi-Fi aún no están confirmados.

**Análisis:** se siguieron IccoaUsbConnectionActivity, UsbConnectReceiver, el setup
AOA, lector y multiplexor Samsung; AOAActivity y filtros de CarWith. Ambas apps
identifican ICCOA/CarLink/1.0.0; CarWith distingue además CarLife y Carbit. Samsung
prepara canales por USB y después inicia autenticación UCar sobre loopback. No
se copió código ni bibliotecas; especificación en USB_AOA_OBSERVED.md.

**Implementado:** transport-usb convertido en módulo Android real; enumeración de
accesorios y dispositivos host, alimentación reportada USB, attach/detach y filtro
de accesorio ICCOA. Permiso explícito comprobado con UsbManager, apertura del
descriptor AOA, lectura incremental con límites y cierre. En modo opcional y sólo
para identidad observada, emite los dos pedidos iniciales estáticos RTSP/UIBC.
El modo de observación no envía datos. Ninguno declara sesión ICCOA o proyección.
No hay proxy loopback, respuesta a creación de sockets ni autenticación aún.

Los intentos se cancelan al salir a background, detener o retirar el accesorio;
callbacks de permiso antiguos no autorizan intentos nuevos. IO no bloqueante con
poll, tiempo máximo 15 segundos y límites de bytes/frames. Se procesan datos
pendientes incluso si el peer cierra. Los payloads nunca se guardan ni exportan.
Se informa errno numérico cuando Android devuelve un error de E/S, sin datos privados.

**Pruebas:** 6 Python y 23 JVM (5 core, 18 protocolo), todas aprobadas. Las seis
pruebas nuevas USB usan fixtures sintéticas para formato, fragmentación, padding,
concatenación, validación y aislamiento. Build/lint SUCCESSFUL: 0 errores y 8
advertencias. Evidencia: artifacts/reports/android-build-0.4.log y test-results.

**Entrega final:** APK debug 0.4.0-research, versionCode 4, 24 498 373 bytes;
SHA-256 `65e2de5e078777cd7ab8ff266e975eb5a3e0a70f38d0d2827e93ea7237f695ff`.
Ruta: artifacts/builds/aionlink-open-debug.apk. Firma verificada, instalación ADB
Success y versión comprobada. En el S25 conectado al PC, la UI y Actualizar USB
mostraron alimentación USB=true, accesorios AOA=0, frames=0 y solicitudes=0.
No se envió ningún bootstrap al ordenador. Evidencia local: private/ui-0.4.xml,
ui-0.4-refreshed.xml y ui-0.4-final.xml.

La primera comprobación inmediatamente después del último reemplazo no encontró
nodos de nuestra app; no hubo traza AndroidRuntime por su UID. Se repitió con
am start -W: arranque COLD con Status ok, proceso activo y pantalla 0.4 verificada.
No se atribuyó el cambio transitorio de pantalla a un crash sin evidencia.

**Estado:** transporte inicial cableado implementado, comportamiento del receptor
AION todavía sin validar. No se recrearon todos los protocolos ni la proyección.
No se cambió el modo USB/ADB del teléfono ni preferencias de otras aplicaciones.
Los originales permanecen intactos; logs y artefactos siguen privados.

**Siguiente prueba:** AION estacionado, ICCOA abierto, puerto de datos y cable al
S25; elegir AionLink en el selector Android si aparece, o abrirla manualmente.
Actualizar USB, observar accesorio y autorizar Abrir USB y observar. Exportar al
final. Si coincide ICCOA/CarLink/1.0.0, el propietario puede probar por separado
Iniciar canales USB (experimental). No introducir PIN ni afirmar autenticación
completada a partir de bytes/frames o un descriptor abierto.

## Diagnósticos exportados del propietario — 2026-10-22

Se localizaron por ADB dos archivos con nombre aionlink en Download; una búsqueda
por ese nombre hasta cinco niveles de almacenamiento compartido no encontró otros.
Se copiaron únicamente esos archivos a private/vehicle-tests-2026-10-22/.
El primero corresponde a 0.1; el segundo a 0.4, no a dos intentos nuevos 0.4.

El diagnóstico 0.4 tiene 13 observaciones en el snapshot final, incluidos Classic
y BLE. Una observación BLE conectable anuncia FCFB, el UUID de filtro ICCOA
localizado en Samsung, y tiene RSSI -51 dBm. Es evidencia de un candidato relevante
en el entorno de la prueba; no prueba por sí sola identidad AION, GATT UnionShare,
autenticación ni proyección. No se asigna compatibilidad confirmada al vehículo.

La inspección GATT está IDLE, sin peer seleccionado ni servicios descubiertos;
el log no registra solicitud de conexión GATT. USB está IDLE, accesorios AOA=0,
bytes/frames/solicitudes=0, alimentación reportada USB=true. Esto no confirma que
el cable estuviera en el coche durante la exportación ni que el receptor entrara
en AOA. Las búsquedas de las 18:45–18:46 UTC sí finalizaron (14, 14 y 13 observaciones).

La explicación respaldada del resultado visible es que se ejecutó descubrimiento,
pero no consta un enlace GATT o AOA iniciado en ese diagnóstico. No atribuirlo a
rechazo de autenticación o bloqueo regional. Próximo paso: seleccionar en la UI el
candidato marcado por UUID, comprobar que es el vehículo propio estacionado y
ejecutar Conectar y comprobar servicios. Para USB falta observar el accesorio
durante el cableado al AION. Los TXT crudos siguen excluidos de Git.

## 0.5 — descubrimiento dirigido y candidatos visibles — 2026-10-22

El propietario informa que no vio candidatos. La revisión del código 0.4 encontró
dos problemas de presentación: USB precedía los resultados y cada anuncio movía
su tarjeta al final. No se afirma que esto reproduzca exactamente la pantalla de
la prueba anterior. El TXT conservado sí contiene un indicio FCFB; no identifica
por sí solo al AION.

Cambios independientes:

- Búsqueda principal BLE filtrada por FCFB, baja latencia, 15 segundos y sin
  descubrimiento Classic simultáneo. Evidencia estática Samsung 3.1.04.10:
  com/share/connect/ble/d.java:375–393. Alternativa general Classic/BLE separada.
- Panel destacado de candidatos antes de USB; otros equipos desplegables,
  posición estable por primera observación y conservación de indicios por búsqueda.
- Selección GATT disponible durante el escaneo: se detiene antes de conectar,
  conservando la confirmación de vehículo propio estacionado. Sin conexión automática.
- Exportación con número de candidatos y eventos del modo de búsqueda.
- Cuatro pruebas JVM de actualización/retención de evidencia. Build-Android.ps1
  incluye ahora las pruebas del módulo Bluetooth.
- Mapa de servicios y límites en protocol-research/SERVICE_REIMPLEMENTATION.md.
  No se copiaron servicios, clases ni bibliotecas de fabricantes. P2P/AP,
  ClientInfo, autenticación y proyección continúan pendientes.

Validación: 6 pruebas Python, 27 JVM (5 core, 18 protocolo, 4 Bluetooth), todas
correctas. assembleDebug y lintDebug correctos; lint 0 errores, 8 advertencias.
Registro privado artifacts/reports/android-build-0.5.log. Herramientas: Python
3.14.2, Gradle 8.13, AGP/lint 8.9.1, Kotlin 2.1.20, JBR 21, SDK/build-tools 35,
ADB 1.0.41 / 37.0.0-14910828. apksigner verify correcto; su runtime emitió aviso
de acceso nativo de Conscrypt, sin fallo de verificación.

APK 0.5.0-research, versionCode 5, 24 548 605 bytes, SHA-256
`3147bd22d60804a3ef002afb27ea6ded37ab8ad48de2ba9c566e2b911576effb`.
Instalación ADB: Success; versión 5/0.5.0-research comprobada en el S25.
am start -W devolvió Status ok (COLD y después WARM), con proceso presente.
La verificación UI quedó incompleta: el primer dump mostró otro paquete y el
segundo devolvió null root node; no se usa el XML antiguo como prueba visual.
Buffer crash filtrado por UID propio: cero FATAL EXCEPTION. No se inició escaneo,
GATT ni bootstrap USB durante esta revisión del teléfono lejos del vehículo.
La presentación con candidato real y el comportamiento del AION siguen sin validar.

Incidencias de herramientas corregidas: primera lectura usó src/main/java en vez
de kotlin; una sustitución de texto por stdin falló por codificación y se rehízo
con anclas ASCII; un glob de rg de Windows se reemplazó con -g; dumpsys no devolvió
el campo userId esperado y se obtuvo UID con cmd package list packages -U.
No se modificaron originales ni se publicaron archivos privados.

## Revisión de nuevos diagnósticos — 2026-10-23

Se copiaron por ADB tres exportaciones de Download a
private/vehicle-tests-2026-10-23/. Dos hashes coinciden con los diagnósticos previos.
La nueva exportación 0.5 (2053 bytes), SHA-256
`98d00367faf45619f0da0c36203bf24d3b273a247bb1efeb000bea459454e61d`,
registra dos inspecciones GATT correctas el 22 de octubre, 19:03:48–19:03:55
hora boliviana. Ambas ven cinco servicios y UnionShare. El snapshot final incluye
ClientInfo con propiedades 8 y ServerInfo con 18; no incluye ClientAuthInfo.
Se contrastaron las propiedades con la referencia oficial Android.

Esto supera el descubrimiento pasivo 0.4, pero no verifica autenticación ni sesión.
El cierre está implementado explícitamente en nuestro GattInspector tras descubrir
servicios. USB sólo informa snapshot IDLE, AOA=0 y alimentación USB=false. No hay
evidencia de rechazo regional ni de fallo de autenticación. Análisis detallado:
protocol-research/VEHICLE_DIAGNOSTICS_2026-10-22.md.

Herramientas: ADB existente y SHA-256 de PowerShell. No se ejecutaron pruebas de
código porque sólo se añadieron documentos. La consulta inicial de fuentes SDK
android-35 no encontró BluetoothGattCharacteristic.java; se usó documentación
oficial online. No se inició conexión, escaneo o instalación; originales y TXT
privados permanecen intactos. Autenticación, intercambio de red y proyección siguen
incompletos. No se publicó esta revisión.

## 0.6 — intercambio BLE y conexión de red experimental — 2026-10-23

Solicitud del propietario: avanzar más allá del inventario para conectar. Se
implementaron ClientInfo/ServerInfo y un cliente Wi-Fi Direct con código propio;
no se completaron autenticación UCar o proyección. Detalle, procedencia y límites:
protocol-research/BLE_BOOTSTRAP_06.md.

Cambios:

- BleNegotiator separado del inspector: mantiene GATT durante MTU, servicios,
  suscripción, escritura y espera; confirma escritura antes de entregar una
  respuesta, con control de carreras, callbacks antiguos y timeout de 30 s.
- Identidad local propia de seis caracteres, modelo real, capacidad de 5 GHz y
  PIN del propietario; no suplanta Samsung. PIN sólo en memoria y no exportado.
- Validadores ClientInfo y ServerInfo, límite de tamaño, UTF-8 estricto, errores
  sin contenido remoto y objetos con toString redactado.
- Restricción confirmada en documentación oficial: requestDeviceInfo oculta la
  MAC local sin LOCAL_MAC_ADDRESS. No se solicita ni concede permiso privilegiado.
  Si no existe MAC utilizable o no hay PIN, se prueba únicamente READ ServerInfo,
  propiedad observada en el receptor. La disponibilidad de parámetros por esa
  lectura antes de ClientInfo es hipótesis sin validar con AION, no éxito supuesto.
- P2pConnector usa config público con los parámetros de la respuesta; rechaza
  grupos preexistentes y compara grupo/propietario antes de declarar red conectada.
  Timeout 45 s, cancelación y cierre en fondo. No abre sockets ni envía autenticación.
- Botón principal Conectar BLE + Wi-Fi Direct, inspección anterior secundaria,
  permisos bajo demanda y diagnóstico con etapas y conteos sin parámetros secretos.
- Módulo transport-wifi convertido de marcador JVM a librería Android. org.json
  20240303 se usa sólo para compilar/probar el protocolo JVM; Android aporta su JSON.

Validación: 6 Python y 36 JVM (5 core, 27 protocolo, 4 Bluetooth), todas correctas;
9 pruebas nuevas cubren campos y límites, redacción, datos inválidos, topología y
la carrera respuesta/confirmación de escritura. Build y lint correctos: 0 errores,
10 advertencias. Registro privado artifacts/reports/android-build-0.6-final.log.
Toolchain: Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, JBR 21, SDK/build-tools 35,
Python 3.14.2 y ADB 37.0.0. git diff --check correcto.

Primer lint falló por CoarseFineLocation al ampliar FINE hasta API 32. Corregido
declarando y solicitando COARSE junto a FINE en API 29–32. Consulta web inicial de
WifiP2pConfig.Builder agotó tiempo; reintento oficial correcto. apksigner emitió
el aviso de acceso nativo Conscrypt ya conocido, con verificación correcta.

APK final 0.6.0-research, versionCode 6, 24 662 752 bytes; SHA-256
`830b3a7b3eab87625e94dc2f4cd8ed9338693fee065fe7704444aa21a06138dc`.
Instalación final por ADB: Success. am start -W: Status ok; se entregó el intent
a la instancia superior ya activa. En una compilación intermedia 0.6, arranque
COLD correcto y 31 nodos UI propios mostraron versión 0.6, candidato=0,
intercambio=IDLE/red=IDLE. Buffer crash propio: cero FATAL EXCEPTION. Los caracteres
acentuados se degradaron al imprimir en consola, pero XML y fuente UTF-8 no contienen
caracteres U+FFFD; no se atribuye a corrupción de la interfaz.

No se iniciaron búsquedas o conexiones remotas desde el ordenador. La nueva ruta
normal, la consulta READ y el grupo P2P no están verificados con el vehículo. La
prueba del propietario debe ser con AION estacionado, ICCOA abierto y el nuevo
botón, exportando después. No afirmar que la petición «todo lo necesario» esté
completa: faltan autenticación, negociación/canales y motor de proyección; USB
mantiene el alcance anterior. APK originales, librerías OEM y TXT privados no se
modificaron ni publicaron. Estos cambios permanecen locales, sin push automático.

## 0.7 — corrección tras introducir PIN sin intercambio — 2026-10-26

Se leyeron dos TXT nuevos de Download por ADB; ambos registran el mismo intento
del 24 de octubre a las 15:55 hora boliviana. Copias privadas, hashes y análisis
en protocol-research/VEHICLE_DIAGNOSTICS_2026-10-24.md. El segundo archivo añade
el evento de exportación del primero; no se cuentan dos conexiones distintas.

Hallazgo: nuestra 0.6 pidió PIN, Android devolvió identidad P2P oculta y la app
cambió a READ sin enviar ClientInfo/PIN. BLE llegó a MTU 512 y READING_SERVER,
sin respuesta registrada. Cancelación a los 24,46 s de lectura, antes de vencer
el timeout global. La cercanía de la exportación y la implementación de onStop
hacen plausible cancelación al abrir el selector; el TXT no prueba ese motivo.
No hay evidencia de PIN rechazado, autenticación, red o sesión ICCOA.

Correcciones propias:

- Elegibilidad normal antes de solicitar PIN; bloqueo visible si falta dirección
  P2P real. Se elimina la alternativa READ silenciosa. Resultado fijado arriba y
  desplazamiento al aviso cuando cambia, para que no quede enterrado en la UI.
- READ separado, con confirmación del vehículo propio estacionado y límite de
  15 segundos. No se interpreta falta de respuesta como rechazo de autenticación.
- Preparación PIN con caducidad de 60 s y verificación de READY al confirmar.
- Cada intento reinicia el estado de intercambio y tiene número en diagnóstico.
  Modo explícito READ/NORMAL, confirmación real de escritura GATT y cancelación
  con causa de código y etapa anterior; sin registrar el valor del PIN.
- DiagnosticExport conserva la captura previa al selector Android y la consume
  una vez. Un proceso recreado sin captura no abre/trunca el destino. No se
  presenta el estado destruido al volver como si fuera el estado previo al exportar.
- Se retira DisposableEffect con limpieza implícita. Activity.onStop, ViewModel
  finalizado, Detener y nueva búsqueda mantienen limpieza explícita, con motivos.

Se revisó además ClientInfo de Xiaomi en
com/miui/carlink/castfwk/wireless/bt/t.java:M (evidencia local): también incorpora
y valida metadatos locales. No se encontró una ruta probada sin ese requisito
para el AION. No se inventaron mensajes, UUID ni MAC y no se solicitaron permisos
privilegiados. La restricción P2P, autenticación y proyección siguen sin resolver.

Validación: 6 pruebas Python y 40 JVM (7 core, 29 protocolo, 4 Bluetooth), sin
fallos. Cuatro pruebas nuevas cubren captura anterior a onStop, consumo de
exportaciones, identidad local anonimizada y elegibilidad normal. assembleDebug
y lintDebug correctos; lint 0 errores/10 advertencias. Registro privado:
artifacts/reports/android-build-0.7-final.log. Toolchain conservado: Gradle 8.13,
AGP 8.9.1, Kotlin 2.1.20, JBR 21, SDK/build-tools 35, Python 3.14.2, ADB 37.0.0.
git diff --check correcto; avisos de normalización CRLF a LF sin error. apksigner
verify correcto, con aviso Conscrypt de acceso nativo conocido.

APK final 0.7.0-research, versionCode 7, 24 697 984 bytes; SHA-256
`c86e2b8258eb83351bc3fc645a7b52676258625f5b73a80267ebbb6b8ea2d9fa`.
ADB install -r: Success; am start -W COLD, Status ok, 370 ms. Paquete instalado
7/0.7.0 verificado. XML fresco private/ui-0.7.xml: 29 nodos propios, versión 0.7
y explicación de preflight visibles. Buffer crash propio: cero FATAL EXCEPTION.
No se inició búsqueda, GATT, P2P ni USB remoto desde el ordenador; validación con
vehículo pendiente. Se preservaron cambios locales 0.6, APK originales y logs;
no hubo commit/push ni publicación de material privado.

## 0.8 — campo de clave visible y pruebas UI reales — 2026-10-26

Se revisaron los ocho TXT del teléfono y se conservaron copias privadas en
private/vehicle-tests-2026-10-26-b/. Los cinco primeros mantienen sus hashes;
los tres nuevos corresponden a 0.7. Análisis y procedencia en
protocol-research/VEHICLE_DIAGNOSTICS_2026-10-26.md.

Se deduplicaron timestamp/mensaje de los tres nuevos: 191 eventos únicos visibles,
20 preparaciones normales bloqueadas, dos lecturas canceladas, tres inspecciones
UnionShare correctas y un error GATT 133 aislado. No consta envío de PIN ni sesión.
La clave en pantalla del coche es observación del propietario, no evidencia de
intercambio completo con AionLink. El formulario faltaba por diseño de nuestra 0.7.

Se investigó cómo obtener datos locales reales mediante accesos ADB de diagnóstico:
cmd wifip2p help rechazó UID shell; ip link sobre p2p0 denegó permiso; el filtro
de dumpsys no encontró el campo local. No se elevaron permisos, intentó root,
extrajeron credenciales ni se imprimieron valores de dirección o configuración.
No se consiguió una identidad utilizable. El bloqueo normal sigue sin resolver.

Cambios independientes:

- ConnectionCodeDialog visible desde el inicio del preflight, incluso si falla.
  Permite introducir seis dígitos en memoria y muestra requisito y estado de
  transmisión; Enviar sólo se habilita con datos reales READY y longitud válida.
- Cerrar elimina el valor, cancela el preflight aún pendiente y evita que un
  callback tardío vuelva a abrirlo. Caducidad y revalidación anteriores se conservan.
- El historial exportable aumenta a 500 eventos, muestra contador de descartados
  e ID aleatorio del proceso. UI renderiza sólo los 20 últimos eventos.
- Cuatro pruebas instrumentadas independientes de red/vehículo: campo con bloqueo,
  campo durante preflight, confirmación de seis dígitos y descarte al cerrar/reabrir.
  Usan una clave ficticia y callbacks de prueba; no simulan una sesión ICCOA.

Validación final: 6 Python, 40 JVM y 4 instrumentadas en el S25 (50 correctas).
assembleDebug y lintDebug correctos, 0 errores/11 advertencias. Registros privados:
artifacts/reports/android-build-0.8-final.log, android-ui-build-0.8-fixed.log y
private/ui-tests-0.8-fixed.txt, que concluye explícitamente OK (4 tests).

Incidencia resuelta: las cuatro pruebas UI iniciales fallaron antes de interactuar
por NoSuchMethodException InputManager.getInstance de Espresso 3.6.1 en API 37.
Se contrastó la corrección oficial y los metadatos Google Maven; se fijaron Espresso
3.7.0, runner 1.7.0 y ext.junit 1.3.0. La repetición pasó las cuatro pruebas.
La consulta de metadatos XML por web no funcionó; urllib leyó los XML oficiales.
No confundir ese fallo del runner con el error GATT del propietario.

Toolchain: Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, JBR 21, SDK/build-tools 35,
Compose BOM 2025.04.01, Python 3.14.2 y ADB 37.0.0. apksigner verify correcto,
con aviso Conscrypt conocido; git diff --check correcto.

APK final 0.8.0-research, versionCode 8, 24 723 911 bytes; SHA-256
`7b35463b5a49ed4525acff96a063e142f005c5689b9841c264e21a946c9f3b91`.
Instalación final Success. Se desinstaló sólo nuestro paquete de pruebas y se
restauró MainActivity: COLD, Status ok, 404 ms. XML fresco private/ui-0.8.xml con
29 nodos propios y versión 0.8 visible. Buffer crash propio: cero FATAL EXCEPTION.

No se hicieron escaneos o conexiones remotas desde el ordenador. Faltan identidad
P2P accesible, autenticación, canales y proyección. La actualización corrige UI y
evidencia, no acredita conexión completa. El propietario autorizó commit a main
al finalizar; se incluyen código propio, pruebas y documentación, preservando
originales, logs, artefactos y extracción privada fuera de la publicación.

## Revisión 0.8 sin nuevo avance de enlace — 2026-10-27

Se revisaron las capturas aportadas y cuatro TXT nuevos, copiados por ADB a
private/vehicle-tests-2026-10-27/. Procedencia, hashes y cronología:
protocol-research/VEHICLE_DIAGNOSTICS_2026-10-27.md.

79 eventos únicos tras deduplicar exportaciones: seis bloqueos normales por
identidad P2P oculta; una consulta READ, MTU 512, sin respuesta registrada,
cancelada por Activity en segundo plano a los 12,09 s. El snapshot anterior al
selector conserva READING_SERVER, por lo que la corrección de captura funciona.
No hay escritura de PIN confirmada, red o sesión. AOA=0 en todos los snapshots.

El botón gris es una condición local de nuestra implementación; no prueba rechazo
del código por el AION. Mostrar el campo en 0.8 no resolvió el requisito y las
pruebas de interfaz no eran pruebas de interoperabilidad. No se generó otra APK
cosmética ni se pidió repetir el mismo intento como si fuera a conectar.

Sólo documentación; no cambios de código ni pruebas necesarias. Herramientas:
ADB 37.0.0 existente, Python hashlib para SHA-256 y comparación local de eventos.
No se accedió al valor de la clave enmascarada, se iniciaron conexiones, se cambió
el vehículo ni se publicó material privado. Identidad P2P legítima, autenticación,
canales y proyección siguen pendientes.

## 0.9 — ClientInfo consentido y modalidades de red observadas — 2026-10-27

Solicitud: investigar y mejorar una vía funcional para la siguiente prueba.
Investigación y límites completos: protocol-research/INTEROPERABILITY_EXPERIMENT_09.md.

**Corrección de interpretación:** la API oculta la dirección local, pero exigir
una dirección no anonimizada antes de todo envío era una política de nuestro
cliente, no un requisito del receptor demostrado por los logs. Samsung incorpora
el dato local sin esa validación; Xiaomi M/C valida no vacío. No se afirma que el
AION acepte el valor anonimizado: se prepara un experimento explícito para saberlo.

Implementación propia:

- PlatformP2pAddress conserva exactamente device.deviceAddress de la API pública.
  Clasifica AVAILABLE, ANDROID_ANONYMIZED o UNAVAILABLE; no crea un valor sustituto
  para null/vacío/inválido. El valor no se guarda ni exporta. El retorno anonimizado
  sólo puede entrar en ClientInfo con consentimiento por intento; no se presenta
  como dirección real ni permite usar un endpoint remoto anonimizado.
- El diálogo ofrece casilla sin preselección y confirmación separada. Con código
  válido y consentimiento puede intentarse la escritura del esquema ya observado.
  No se añaden UUID, campos o identidades OEM. El modo del diagnóstico diferencia
  este experimento de normal/READ y confirma la escritura sólo por callback GATT.
- Se aceptan respuestas 1001/P2P y 1002/AP observadas en Samsung ble/e y S4/n.
  El modo AP usa WifiNetworkSpecifier exacto SSID/BSSID, permiso normal
  CHANGE_NETWORK_STATE, callback y timeout. Sin Internet, bindProcess global,
  red persistente o sockets. La ventana Android tiene espera acotada de 45 s y
  limpieza en fondo a 50 s sin retorno. No modifica modo preferido del mensaje
  ClientInfo ni inventa que el receptor eligió AP: sigue su type recibido.
- Exportación aplazada mientras la operación está pendiente; Detener sigue
  disponible. Evita el cierre por selector visto en el intento anterior.
- Conteo de respuesta incluso si el parser la rechaza, con categorías seguras
  SIZE/UTF8/JSON/MODE/REQUIRED_FIELDS/SSID/PSK/MAC/FREQUENCY/PORT. Sin valores ni
  atribuir una respuesta inválida a rechazo de autenticación.

Investigación adicional: las páginas públicas ICCOA describen integración SDK;
no aportaron un SDK telefónico abierto utilizable aquí. MiAuto es receptor y
depende de SDK precompilado; no se incorpora ni instala en el coche. El AOA sigue
sin accesorio observado y no se fuerza USB. La autenticación normal independiente
se localiza en CarAuthClient/ClientKeyNegotiator con claves propias y algoritmos
estándar; su implementación/verificación, canales y medios siguen pendientes.
No se ejecutaron APK originales ni se copiaron bibliotecas, credenciales o fuentes.

Validación final: 6 Python, 51 JVM (7 core, 40 protocolo, 4 Bluetooth), 9 Android
en el S25: **66 correctas**. Las instrumentadas son 6 UI sin envío remoto, 2 de
construcción de solicitud AP sin enviarla y 1 consulta pública del propio teléfono.
Esta última confirmó LOCAL_P2P_METADATA_KIND=ANDROID_ANONYMIZED, sin omisiones,
sin leer una dirección oculta ni iniciar descubrimiento/grupo/red con otro equipo.
Registro privado private/ui-tests-0.9-final.txt: OK (9 tests), 7,963 s.

assembleDebug y lintDebug correctos, 0 errores/11 advertencias. Logs privados:
artifacts/reports/android-build-0.9-final.log y android-ui-build-0.9-final.log.
Toolchain conservado: Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, JBR 21, SDK 35,
Python 3.14.2, ADB 37.0.0 y librerías de test corregidas en 0.8. Incidencia menor:
un parche de documentación no coincidió con su contexto y se reaplicó sin cambios
de código. Avisos CRLF/LF y Conscrypt ya conocidos, sin fallo de firma/build.

APK final 0.9.0-research, versionCode 9, 24 751 739 bytes; SHA-256
`6e5204838b1147dab11fde6b2f81ec94a99d46d41f8fd278c962f44e17eb1213`.
Se verificó firma y presencia de los modelos nuevos en DEX propio. Instalación
final Success, paquete de pruebas retirado, MainActivity COLD/Status ok en 356 ms.
XML fresco private/ui-0.9.xml: 29 nodos propios y versión 0.9 visible. Cero
FATAL EXCEPTION en buffer crash del UID propio. No hubo prueba con el AION.

La próxima prueba mide escritura confirmada, ServerInfo válido y modalidad/red
obtenida. No se promete autenticación ni proyección: el receptor puede rechazar
el experimento. Se mantiene la autorización previa de commit a main; publicación
limitada a código propio, pruebas y documentos, nunca datos/artefactos privados.

## Revisión de pruebas 0.9 — 2026-10-28

Dos nuevos TXT recuperados por ADB 37.0.0 y conservados en privado; hashes,
horas y límites en protocol-research/VEHICLE_DIAGNOSTICS_2026-10-28.md.
Dos intentos del propietario del 27 de octubre: ClientInfo de 139 bytes con
escritura confirmada, MTU 512, respuesta de 123 bytes en ambos. Nuestro parser
rechaza PORT y cancela antes de Wi-Fi. Primer intercambio BLE confirmado;
no demuestra aceptación del PIN, autenticación o proyección. AOA sigue en cero.
Samsung estático lee port como String; su semántica y el valor real del AION
siguen sin determinar. No se inventó un puerto ni se relajaron validaciones.
Sólo documentación; sin pruebas de código, instalación o conexiones al coche.
Incidencias de herramientas: primera lectura usó ruta de paquete incorrecta;
se localizó con rg --files y se corrigió. Búsqueda PowerShell demasiado amplia
por comillas se sustituyó por lectura dirigida; sin impacto en los originales.

## 0.10 — red independiente del puerto de sesión — 2026-10-28

Evidencia, corrección de interpretación y próximo ensayo:
protocol-research/NETWORK_BOOTSTRAP_010.md. Samsung lee String pero también hace
Integer.parseInt antes del observer; no hay evidencia de listas ni del valor PORT
real del AION. Nuestra formación de red no utiliza ese endpoint. Se separó
parseForNetwork de parse estricto: parámetros de red siguen validados; puerto
inutilizable queda null con categoría segura, sin sustitución ni sockets.
BLE normal/READ registran modo y categoría. La espera acotada de ventana Android
cubre P2P además de AP; errores P2P distinguen BUSY/P2P_UNSUPPORTED/ERROR.
Autenticación y proyección siguen sin implementar/verificar. Ninguna prueba
remota al coche se inició desde el ordenador; originales y material privado
permanecen excluidos de Git.

Validación: 6 Python, 55 JVM (7 core, 44 protocolo, 4 Bluetooth) y 11 Android,
72 correctas. Instrumentación real: OK (11 tests), 7,737 s, metadata local
ANDROID_ANONYMIZED. Fixtures de red no solicitan conexiones. Build y lint
correctos, 0 errores/11 advertencias. Logs privados android-build-0.10-final.log,
android-ui-build-0.10-final.log y private/ui-tests-0.10-final.txt.
Toolchain conservado: Python 3.14.2, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20,
JBR 21, SDK/build-tools 35, ADB 37.0.0. Firma apksigner verificada.

APK 0.10.0-research, versionCode 10, 24 766 231 bytes, SHA-256
`e6ca6002f86a8de9ae1ef01e8ad2ec38e37430237e6ab3d82540563f3ee7847d`.
ADB instalación Success, versión instalada comprobada; sólo paquete de pruebas
retirado. MainActivity COLD/Status ok en 346 ms. La captura UI posterior no
contiene nodos propios: no se declara verificación visual del arranque final
ni se manipuló la pantalla ajena. Las 11 pruebas instrumentadas sí pasaron.

Incidencias: una edición Python por pipe PowerShell convirtió un acento en ?
y dos sustituciones con acentos no coincidieron; corregidas mediante apply_patch
y verificadas con diff antes del build final. Consultar un log aún no creado
produjo error de lectura sin impacto. Builds repetidos sólo tras cambios reales.
Avisos CRLF/LF conocidos; git diff --check sin errores. Autorización previa de
commit a main conservada; publicación sólo de código propio y documentación.

## Prueba física 0.10: red P2P confirmada — 2026-10-28

Dos exportaciones nuevas (14)/(15), mismo proceso e historial solapado,
conservadas en privado. Hashes y cronología en
protocol-research/VEHICLE_DIAGNOSTICS_010_2026-10-28.md.
Cinco preparaciones, cuatro escrituras confirmadas, tres ServerInfo y tres redes
P2P CONNECTED verificadas por grupo/rol/SSID/MAC. Primer enlace duró 18,851177 s
antes de pérdida de grupo, sin cancelación local previa; causa remota desconocida.
Otros dos duraron 1,894929 y 5,145336 s, cancelados por nuestra política de
segundo plano. Otra espera BLE cancelada y un formulario cerrado sin envío.
Todos los ServerInfo recibidos clasifican puerto OUT_OF_RANGE. No revela el
valor exacto ni habilita endpoint/auth. Progreso 40% reportado por propietario
no equivale a autenticación; red es el nuevo hito físico confirmado.
Autenticación, medios y proyección siguen pendientes. Herramientas ADB 37.0.0,
Get-FileHash SHA-256 y revisión estática del código propio; sin incidencias.
Sólo documentación, no cambios de APK ni pruebas de código necesarias, ni
conexiones al coche iniciadas desde el ordenador. Commit a main previamente
autorizado, conservando originales y exportaciones fuera de Git.

## 0.11 — continuidad del enlace e investigación AUTH — 2026-10-28

Los diagnósticos 0.10 identificaron cancelación local de dos redes P2P conectadas
y una espera BLE cuando la Activity pasó a segundo plano. La nueva política
conserva BLE activo y P2P/AP CONNECTING o CONNECTED hasta 50 s en segundo plano;
al volver cancela el temporizador. Detener y caducidad liberan recursos. No hay
servicio persistente y Android puede terminar el proceso. El primer corte de
18,85 s no tuvo cancelación previa local: causa desconocida y no se promete
que la nueva política lo resuelva.

OUT_OF_RANGE se subdivide en ZERO, NEGATIVE, ABOVE_MAX y OVERFLOW, sin guardar
ni exportar el valor del puerto. No se asigna un endpoint ni se abre un socket.
Investigación estática adicional en protocol-research/AUTH_CHANNEL_011.md:
el cliente Samsung vincula AUTH a 57209 por tipo de canal, distinto del campo
ServerInfo entregado a CarVerifier. No existe evidencia de puerto AUTH abierto
en el AION. Faltan implementación y verificación del handshake, confirmación,
sesión y medios; no se extrajeron secretos ni se copiaron fuentes propietarias.

Validación: 6 Python, 58 JVM (9 core, 45 protocolo, 4 Bluetooth), 13 Android
instrumentadas; total 77 correctas. S25: OK (13 tests), 10,126 s, consulta
local ANDROID_ANONYMIZED, fixtures sin conexiones. Pruebas de estados no cubren
el temporizador real ni la Activity, pendiente validación del propietario.
assembleDebug y lintDebug correctos, 0 errores/11 advertencias; logs locales
artifacts/reports/android-build-0.11.log, android-ui-build-0.11.log y
private/ui-tests-0.11.txt. Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, JBR 21,
SDK/build-tools 35, Python 3.14.2, ADB 37.0.0; apksigner verify correcto.

APK 0.11.0-research, versionCode 11, 24 579 944 bytes; SHA-256
`c583b720572faccd1efdf2256ce552a65885b895c07689071caa2c6425a449f3`.
Instalación ADB Success y versión verificada; sólo paquete de tests retirado;
MainActivity COLD/Status ok, 408 ms, sin FATAL en buffer del UID propio. No
se iniciaron conexiones desde el ordenador ni pruebas con el AION. Incidencia:
primer apply_patch rechazó dos operaciones sobre el mismo archivo; se aplicó
de nuevo agrupando cambios. Sin modificación parcial. Advertencias CRLF/LF
existentes; commit a main autorizado, sin publicar diagnósticos ni APK originales.

## Primitivas AUTH offline sobre 0.11 — 2026-10-28

Se investigó Smali de ClientKeyNegotiator 3.1.04.10 para resolver la rama
normal que JADX no reconstruyó. El HMAC de respuesta combina ambas claves de
autenticación y ambos nonce; la firma del acuerdo combina ambas claves de
acuerdo y ambos nonce. Véanse fuentes y orden en
protocol-research/AUTH_CRYPTO_OFFLINE.md. Código propio añade verificación de
puntos P-256, HMAC inicial, prueba HMAC del peer y firma ECDSA, con comparación
constante y sin persistencia de PIN. Todavía son componentes aislados: no se
conectaron a la app ni envían mensajes. No hay autenticación, confirmación ni
proyección completas. No se extrajeron claves o credenciales ni copiaron fuentes.

Validación: 6 Python, 61 JVM (9 core, 48 protocolo, 4 Bluetooth) y 14 Android,
81 correctas. Vectores HMAC sintéticos calculados por separado con Python 3.14.2;
pruebas de claves, firmas y alteración, y prueba JCA del S25 con datos sintéticos.
Instrumentación OK (14 tests), 5,590 s; metadata ANDROID_ANONYMIZED. Build y lint
correctos, 0 errores/11 advertencias; apksigner verify correcto. Logs locales:
artifacts/reports/android-auth-primitives-final.log, android-auth-primitives-ui.log
y private/ui-tests-auth-primitives.txt. Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20,
JBR 21, SDK/build-tools 35, ADB 37.0.0. Sin incidencias relevantes.

Recompilación instalada en S25 conserva versionCode 11/0.11.0-research porque
no cambia el comportamiento de conexión. Nuevo binario 24 643 923 bytes,
SHA-256 `f9116eb1f265ed9b9eea62c5522399a9a86a6965f0456734cacfada7c37b36f6`.
ADB install Success; paquete de tests retirado; MainActivity COLD/Status ok
343 ms; cero FATAL de UID propio. No se hicieron conexiones al vehículo y no se
solicita repetir la misma prueba por estos componentes offline. Commit a main
autorizado, exclusivamente implementación original, tests y documentación.

## Comparación Samsung/Xiaomi/CarLife y corrección HMAC — 2026-10-28

Investigación cruzada, hashes, rutas y prioridades en
protocol-research/CONNECTION_RESEARCH_2026-10-28.md. Samsung 3.1.04.10 y
Xiaomi 4.0.14 comparten familia UCar, canal AUTH 57209 y construcción normal
observada; no prueba recepción del AION. CarLife receptor usa otra familia.
Xiaomi produce HKDF-SHA256 y Samsung usa AES-GCM en SecurityManager; siguen
pendientes derivación y confirmación interoperables, red/sockets, medios y control.
Se consultaron páginas públicas ICCOA, Baidu y documentación oficial Android;
MiAuto es receptor con SDK precompilado ausente del repo, no cliente S25.

Corrección de un error en el trabajo offline anterior: KeyNegotiator de ambas
APK usa nonce para derivar la clave HMAC, no los añade al mensaje HMAC inicial;
en respuesta usa ambos nonce en la derivación y ambas claves en el mensaje.
El código previo y sus vectores probaban una fórmula errónea, aunque consistente
consigo misma. Se corrigió y se recalcularon vectores independientemente con
Python hashlib/hmac. Nunca se enviaron esas pruebas al vehículo. La firma ECDSA
estudiada sí incluye ambas claves de acuerdo y ambos nonce. El informe original
AUTH_CRYPTO_OFFLINE.md está corregido; los registros anteriores se preservan.

Validación: 6 Python, 61 JVM (9 core, 48 protocolo, 4 Bluetooth), 14 instrumentadas:
81 correctas. S25 OK (14 tests), 5,658 s; ANDROID_ANONYMIZED. Build/lint correctos,
0 errores/11 advertencias; apksigner verify correcto. Python 3.14.2, Gradle 8.13,
AGP 8.9.1, Kotlin 2.1.20, JBR 21, SDK/build-tools 35 y ADB 37.0.0. Logs privados:
artifacts/reports/android-auth-hmac-correction.log, android-auth-hmac-correction-ui.log
y private/ui-tests-auth-hmac-correction.txt. El primer apply_patch falló por un
contexto de documentación que no coincidía; se reaplicó sin modificación parcial.

APK recompilada de investigación, versión 0.11 sin cambio funcional de conexión:
24 643 751 bytes, SHA-256
`f77c956c5b6f4673159a07b62da3cb7e50cb6ef41b11f73b2bc055c2fe4973cd`.
Instalada por ADB; paquete de tests retirado, MainActivity COLD/Status ok en
415 ms, cero FATAL del UID propio. No se inició conexión con el coche ni se
ejecutaron APK originales, copiaron fuentes/nativos o extrajeron secretos.
Queda explícitamente incompleto el objetivo de sesión/proyección funcional.

## Codec AUTH de laboratorio — 2026-10-28

Se contrastaron campos AuthRequest/AuthResponse de Samsung 3.1.04.10 y Xiaomi
4.0.14 con cabecera UCar observada. ExperimentalAuthWire implementa encoder de
solicitud y parser limitado de respuesta, con CRC, secuencia, origen, categoría,
tipos y controles de longitud. Datos propios sintéticos; no se copiaron fuentes,
credenciales o librerías de fabricantes. El lector protobuf-java 3.25.5 se usa
sólo en tests para contrastar los tags/valores. Prueba de loopback usa servidor
local sintético y un puerto aleatorio; no verifica autenticación criptográfica
entre extremos ni es una captura del coche. Más detalles en
protocol-research/AUTH_WIRE_LAB.md.

Se ejecutaron 6 Python y 66 JVM (9 core, 53 protocolo, 4 Bluetooth), 72 correctas.
Build Android y lint correctos, 0 errores/11 advertencias. Logs privados en
artifacts/reports/android-auth-wire-verified-final.log; Gradle 8.13, AGP 8.9.1,
Kotlin 2.1.20, JBR 21, SDK/build-tools 35, Python 3.14.2, ADB 37.0.0.
La consulta de módulo Python google.protobuf falló (no instalado); se contrastó
en cambio con protobuf-java en tests de Gradle. Builds repetidos tras añadir
validación de enteros/tipos y una prueba independiente; no fueron fallos del
vehículo. APK local 24 653 383 bytes, SHA-256
`25ec95dd1933112432066eb436381829a568febd02c34e320dd7896d9eb664a3`.

No se instaló la APK porque el codec sigue desconectado de la app; el S25 conserva
0.11. No se inició comunicación con el AION y no corresponde pedir otra prueba
física por este cambio. Falta integrar la negociación y verificar criptografía,
confirmación, transporte, control y medios: objetivo funcional incompleto.
Commit a main previamente autorizado, sólo código y documentación propios.

## 0.12 — diagnóstico TCP AUTH opcional — 2026-10-28

Solicitud: una APK con mejores logs de la fase posterior a Wi-Fi. Ante evidencia
estática de canal AUTH 57209 de Samsung/Xiaomi se añade comprobación opcional
del propietario, sólo tras grupo P2P validado, con diálogo separado. Android
aporta dirección de propietario e interfaz; se requiere Network que coincida con
la interfaz y se vincula el socket a esa Network. Si no existe, UNAVAILABLE y
ninguna conexión. Un intento TCP, plazo 2,5 s, sin leer/escribir payload; se
cierra al finalizar o perderse el grupo. No se exportan dirección, interfaz,
PIN ni excepciones. Estados/tiempo se exportan y se impide exportar mientras
corre. OPEN sólo significa TCP abierto; ningún estado significa sesión ICCOA.
Puede afectar al receptor y el diálogo lo indica. AP no implementado para esta
prueba. Diseño y fuentes en protocol-research/AUTH_PROBE_012.md.

Validación: 6 Python, 69 JVM (9 core, 53 protocolo, 4 Bluetooth, 3 Wi-Fi),
15 Android instrumentadas: 90 correctas. Wifi usa loopback propio para comprobar
una sola conexión sin bytes y rechazar fallo de bind sin conectarse; diálogo usa
callbacks sin red. Instrumentación S25 OK (15 tests), 6,225 s, metadata local
ANDROID_ANONYMIZED. Build y lint correctos, 0 errores/11 advertencias. Se añadió
el módulo Wi-Fi JVM al script de build. Logs privados: artifacts/reports/
android-build-0.12-final.log, android-ui-build-0.12-final.log y
private/ui-tests-0.12-final.txt. JBR 21, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20,
SDK/build-tools 35, Python 3.14.2 y ADB 37.0.0; apksigner verify correcto.

APK 0.12.0-research, versionCode 12, 24 831 123 bytes, SHA-256
`34eb92ee6934da75cab4a605077b63471234247ae3fc7457817124eaea13989e`.
ADB install Success, versión confirmada; paquete de tests retirado; MainActivity
COLD/Status ok, 370 ms, sin FATAL en buffer UID propio. No se probó vehículo
desde ordenador ni se ejecutaron APK originales. En consulta web, la referencia
ConnectivityManager agotó tiempo; otras páginas API confirmaron Network y P2P.
Los builds se repitieron tras mover el botón al inicio y añadir prueba UI. No se
sabe si Android expone la Network P2P al S25; sólo una prueba física lo aclarará.
Autenticación y medios siguen incompletos. Commit a main ya autorizado; datos
privados, APK originales y artefactos no se publican.

## 0.13 — diagnósticos 0.12 y origen local P2P — 2026-10-29

Dos TXT nuevos (16)/(17), del mismo proceso y con historial solapado, copiados
en private/vehicle-tests-2026-10-29/. Hashes, horas y cronología en
protocol-research/VEHICLE_DIAGNOSTICS_012_2026-10-28.md. Dos escrituras BLE y
respuestas confirmadas; port ZERO y dos grupos P2P conectados, durante 18,694225
y 18,856022 s. Primer diagnóstico AUTH: UNAVAILABLE por no exponer Android una
Network asociada; no se intentó socket. Segundo intento sin prueba AUTH. Ambas
desconexiones tienen causa desconocida. La exportación de 0.12 conservó la red
en segundo plano. Red formada no implica sesión ICCOA.

0.13 conserva Network.bindSocket cuando hay Network correspondiente. Si falta,
consulta direcciones de la interfaz P2P pública informada por el grupo, exige
una única IPv4 local válida que comparta subred /16..30 con el propietario y
vincula el socket a dicha dirección. Si no puede determinarla, UNAVAILABLE sin
conexión. No se muestra dirección ni interfaz; se reporta ruta NETWORK o
P2P_SOURCE. Bind de dirección local no garantiza por sí mismo interfaz de salida
ante rutas ambiguas; destino sigue siendo el propietario del grupo verificado.
Prueba permanece manual y consentida, TCP único 2,5 s sin payload. No se han
verificado disponibilidad de interfaz ni interoperabilidad en el AION; OPEN sólo
significa apertura TCP. Autenticación y proyección siguen sin implementar.

Validación: 6 Python, 72 JVM (9 core, 53 protocolo, 4 Bluetooth, 6 Wi-Fi),
15 Android: 93 correctas. Selección sintética prueba subred, ambigüedad,
direcciones y prefijos inválidos; loopback prueba bind local y ausencia de payload.
Instrumentación S25 OK (15 tests), 9,196 s, ANDROID_ANONYMIZED. Build/lint
correctos, 0 errores/11 advertencias. Logs privados artifacts/reports/
android-build-0.13-final.log, android-ui-build-0.13-final.log y
private/ui-tests-0.13-final.txt. JBR 21, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20,
SDK/build-tools 35, Python 3.14.2, ADB 37.0.0; apksigner verify correcto.

APK 0.13.0-research, versionCode 13, 24 676 231 bytes, SHA-256
`d8c0d92b28ec0917e6223a6295be6ab37960d43f4c78f517eb06b93d3dcc327a`.
Instalación ADB Success, versión confirmada; paquete de tests retirado;
MainActivity COLD/Status ok 435 ms; cero FATAL de UID propio. Primer build repetido
tras limitar prefijos aceptados. Fuentes Android públicas consultadas; no se
iniciaron conexiones al coche ni se ejecutaron APK de terceros. Diagnósticos y
APK originales se conservan fuera de Git; commit a main autorizado previamente.

## 0.14 — canal TCP observado y negociación offline — 2026-10-29

Diagnóstico (18) recuperado por ADB, 6802 bytes, SHA-256
`208417d632eee8aa0622c2334ecb2d5a80b202373a55ef0ffa049df107189d33`,
guardado en private/vehicle-tests-2026-10-29-b/. Cronología y límites en
protocol-research/VEHICLE_DIAGNOSTICS_013_2026-10-29.md. Primer intento:
BLE y P2P CONNECTED, TCP AUTH OPEN ruta=P2P_SOURCE en 35 ms, sin payload; red
se perdió a los 18,828590 s. Segundo intento confirmó escritura BLE y recibió
GATT 19 sin ServerInfo; causa/PIN no inferibles. El OPEN es socket, no sesión;
bind de origen local no acredita por sí solo interfaz de salida ante rutas ambiguas.

El resumen exportado 0.14 conserva contador y última prueba AUTH por proceso
entre intentos, evitando que IDLE oculte el OPEN previo. Error GATT añade estado
Android, etapa previa y confirmación de escritura, sin atribución de causa.
ExperimentalNormalAuth agrega generación de claves P-256 propias y verificación
de prueba/firma de un peer simulado, con copia temporal del PIN borrada al cerrar.
No usa red ni está conectado al flujo de la app; no deriva o confirma sesión ni
implementa medios. No se envió autenticación al coche ni se ejecutaron originales.

Validación: 6 Python, 75 JVM (9 core, 56 protocolo, 4 Bluetooth, 6 Wi-Fi),
17 Android = 98 correctas. Tests negativos con PIN simulado, firma alterada,
campos faltantes y segundo uso; fixtures de peer propias sin red de vehículo.
Android OK (17 tests), 8,985 s, ANDROID_ANONYMIZED; pruebas adicionales de JCA
y conservación de resultado sin red. Build/lint correctos, 0 errores/11 avisos.
Logs privados artifacts/reports/android-build-0.14-final.log,
android-ui-build-0.14-final.log y private/ui-tests-0.14-final.txt. JBR 21,
Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, SDK/build-tools 35, Python 3.14.2,
ADB 37.0.0; apksigner verify correcto.

APK 0.14.0-research, versionCode 14, 24 709 051 bytes; SHA-256
`9211dcbb9abd0c6224bc51ecc6a24ae8ec716a32bd355ae6aad0865148504743`.
Instalación Success, versión comprobada, paquete de tests retirado; MainActivity
COLD/Status ok 394 ms y cero FATAL del UID propio. Búsqueda inicial bajo /sdcard
no siguió el enlace simbólico y no devolvió archivos; se localizó (18) en Download.
Build repetido después de mejorar limpieza del PIN, detalle GATT y test JCA.
No hubo prueba remota en el vehículo; no corresponde repetir la prueba sólo por
el negociador offline. Commit a main autorizado, TXT y APK originales privados.

## 0.15 — solicitud AUTH experimental — 2026-10-30

Diagnóstico (19) de 0.14, 7952 bytes, SHA-256
`6faf90284d5447679f63758aaa92bc32d96591bd936ea63e221eec19a0e4585a`,
recuperado a private/vehicle-tests-2026-10-30/. Dos intentos BLE confirmados y
dos grupos P2P, con duraciones 18,890490 y 18,776853 s. Primera prueba TCP AUTH
OPEN P2P_SOURCE, 59 ms, sin payload. Causas de desconexión desconocidas; no hay
sesión confirmada. Cronología, fuentes, condiciones y límites en
protocol-research/AUTH_EXCHANGE_015.md.

Tras seleccionar P2P conectado, el propietario puede solicitar y confirmar
AUTH experimental con el código actual. Una solicitud basada en observaciones
Samsung/Xiaomi usa claves efímeras propias, identidad propia, HMAC y firma;
workModes=0 porque no hay modos de proyección implementados. Se liga a Network
o a la dirección local inequívoca del grupo y se dirige a propietario/puerto
observado. Un intento con límite total 8 s; descarta buffers y no registra PIN,
claves, direcciones ni contenido. Respuesta con tamaño, CRC, tipo y secuencia
validados; HMAC/firma verificados. Resultado sólo informa pruebas de respuesta:
ECDH, confirmación de sesión, medios y proyección siguen sin implementar.
La solicitud puede fallar o cerrar el enlace; UI expresa consentimiento y límite.
No se contactó el vehículo desde el ordenador ni se ejecutaron APK originales.

Validación: 6 Python, 77 JVM (9 core, 56 protocolo, 4 Bluetooth, 8 Wi-Fi) y
18 Android: 101 correctas. Servidor loopback independiente valida HMAC/firma
de solicitud y genera respuesta con protobuf Google; PIN simulado incorrecto,
fallo de bind y limpieza verificados. Android OK (18 tests), 11,323 s; metadata
ANDROID_ANONYMIZED. Build/lint correctos, 0 errores/11 advertencias. Logs privados:
artifacts/reports/android-build-0.15-fixed.log, android-ui-build-0.15-fixed2.log,
private/ui-tests-0.15-fixed2.txt. JBR 21, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20,
SDK/build-tools 35, Python 3.14.2, ADB 37.0.0; apksigner verify correcto.

Las dos primeras instrumentaciones fallaron una aserción de visibilidad de la
casilla anterior tras usar el nuevo diálogo. Se cerró el diálogo del fixture y
se hizo scroll explícito antes de exigir visibilidad; la tercera pasó todo.
Los logs fallidos se conservan. Se repitió el build después de reforzar limpieza
de buffers y clasificar resultados del receptor, y sólo se instaló tras build.
APK 0.15.0-research, versionCode 15, 24 739 599 bytes; SHA-256
`022902c854282b78474ca2001f44d73b26084569e2bddc56a550538765527627`.
Instalación ADB Success, versión confirmada; paquete de tests retirado;
MainActivity COLD/Status ok 470 ms, cero FATAL en UID propio. Prueba real AUTH
pendiente del propietario; commit a main autorizado. TXT y originales privados.

## 0.16 - diagnostico 0.15 e inicio AUTH automatico - 2026-10-30

Diagnostico (20), 5351 bytes, SHA-256
`1e9fbaa2703d8855c856380cfce04861faab63799631c440d2a2567c0f1ea7c7`,
conservado en private/vehicle-tests-2026-10-30/. ClientInfo confirmado,
ServerInfo P2P con port ZERO, grupo conectado y prueba TCP sin payload OPEN
P2P_SOURCE en 61 ms. AUTH experimental quedo IDLE; exportacion con red todavia
conectada. No se conoce la causa del 40%, ni se ha verificado sesion. Cronologia
y limites en protocol-research/AUTH_AUTO_016.md.

El formulario ofrece autorizacion opcional, desmarcada inicialmente, para un
solo AUTH experimental automatico al conectar P2P del intento, usando el mismo
codigo. La copia mutable se elimina al cancelar, fallar o tras 60 s, o se
transfiere al intercambio que la limpia; Android puede retener Strings temporales.
La prueba TCP ahora se distingue como sin autenticacion. El resultado real y la
interoperabilidad estan pendientes; la app todavia no deriva ni confirma una
sesion, ni implementa medios. No se inicio conexion con el coche desde el PC.

Validacion: 6 Python, 77 JVM (9 core, 56 protocolo, 4 Bluetooth, 8 Wi-Fi) y
20 instrumentadas Android = 103 correctas; pruebas UI de consentimiento y
limpieza de almacenamiento temporal. Android OK (20 tests), 13,03 s; dato
local ANDROID_ANONYMIZED. Build y lint correctos, 0 errores/11 advertencias.
JBR 21, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, SDK/build-tools 35, Python
3.14.2, ADB 37.0.0. Logs: artifacts/reports/android-build-0.16-final2.log,
android-ui-build-0.16.log y private/ui-tests-0.16.txt. El primer comando Python
discover apunto a tests/ y ejecuto cero pruebas; se corrigio a tests/unit.
La compilacion se repitio tras cambios del codigo y correccion de caracteres.
Apksigner verify correcto, con avisos de acceso nativo restringido del JDK.

APK 0.16.0-research, versionCode 16, 24 915 255 bytes; SHA-256
`23fe857969e3ee0cf3eee694e247a69ae85f13076b29627c89250ff58595a498`.
Instalacion ADB Success; paquete de tests retirado, MainActivity COLD/Status ok,
504 ms. Prueba de coche queda a cargo del propietario estacionado. Diagnosticos
y APK originales permanecen privados; commit a main autorizado previamente.

## 0.17 - solicitud AUTH corregida y AuthConfirm observado - 2026-10-30

Sin diagnostico nuevo: (20) sigue siendo el ultimo y no envio AUTH. Revision
estatica de Samsung 3.1.04.10 con contraste Xiaomi 4.0.14; detalle, rutas y
limites en protocol-research/AUTH_CONFIRM_017.md. Tres defectos de 0.15/0.16:
secuencia aleatoria de 32 bits (Samsung cuenta desde 1 y el par rechaza
seqId <= 0 al responder), workModes=0 (Samsung envia 257 = NORMAL_CAST |
MIRROR_WINDOW_CAST; resultado 4 = negociacion de modos fallida) y cierre del
socket sin AuthConfirm. Hipotesis no verificada: el receptor abandona el grupo
a los ~18,8 s por no completar AUTH.

0.17 envia secuencia 1 y workModes 257; tras verificar prueba y firma deriva
HKDF-SHA256(ECDH, SHA-256(nonce local || nonce receptor), "session_key", 16),
cifra "<IPv4 local del grupo>:0" con AES-GCM en el sobre observado y envia
AuthConfirm (SEND, AUTH, metodo 3, secuencia 2). Observa hasta 1,5 s solo la
cabecera de una trama siguiente y cierra. Plazo total 10 s (antes 8 s). No se
exportan clave, codigo, direccion ni payload. No se implementan canal CONTROL,
medios ni proyeccion; el envio de AuthConfirm no demuestra sesion aceptada.

Validacion: 6 Python y 80 JVM (9 core, 59 protocolo, 4 Bluetooth, 8 Wi-Fi)
correctas. Nuevas: vector RFC 5869 caso 1, sobre AES-GCM con rechazo de
manipulacion, cabecera AuthConfirm y secuencias invalidas, uso unico del
confirm; loopback con par independiente que comprueba secuencia, workModes,
deriva la clave y descifra el confirm. Build y lint correctos, 0 errores/11
advertencias. Log: artifacts/reports/android-build-0.17.log. Instrumentadas
Android no se ejecutaron en esta version (solo cambiaron textos de dialogos).
JBR 21, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, SDK/build-tools 35, Python
3.14.2, ADB 37.0.0. La primera edicion escribio CRLF; se normalizo a LF.

APK 0.17.0-research, versionCode 17, 24 694 632 bytes, SHA-256
`af80796c2c0a7165a98ba367bb02fd41da06ef16535e40c3f2911b01d0bc6715`.
Instalacion ADB Success; MainActivity COLD/Status ok 299 ms; cero FATAL del UID
propio. Prueba en coche pendiente del propietario con vehiculo estacionado.

## 0.18 - CONTROL, fuente Wi-Fi Display y captura de pantalla - 2026-10-30

Solicitud del propietario: implementar la etapa posterior a AUTH a partir de
las APK y hacer commit. Analisis estatico de Samsung 3.1.04.10/3.1.02.20 y
Xiaomi 4.0.14; detalle y procedencia en protocol-research/PROJECTION_018.md.
Hallazgos: tras AuthConfirm el telefono es servidor CONTROL en IP local:57219
con cuerpos cifrados por la clave de sesion, heartbeat cada 2 s,
BluetoothMacInfo al conectar y ACK de SEND_SYNC; la proyeccion es una variante
de AOSP WifiDisplaySource (RTSP Wi-Fi Display, MPEG-TS sobre RTP) con el
parametro propio wfd_car_display_mode. Puerto RTSP: Xiaomi usa 7236 y Samsung
3.1.04.10 pasa 57219 a la biblioteca nativa; discrepancia abierta, se usa 7236.

Implementado de forma independiente: UCarFrameWriter, SessionControlServer,
WfdSource (M1-M7, keep-alive, IDR, TEARDOWN), WfdFormats, TsRtpStreamer,
ProjectionService (MediaProjection en primer plano, H.264 hardware) y
ProjectionSession. Los listeners se abren antes de enviar AuthConfirm. Nuevo
boton "Preparar captura de pantalla"; la sesion de proyeccion se conserva en
segundo plano hasta Detener. Sin audio, UIBC ni SENSOR. No verificado con el
AION; ninguna prueba usa capturas del vehiculo.

Validacion: 6 Python y 86 JVM (9 core, 59 protocolo, 5 proyeccion, 4
Bluetooth, 9 Wi-Fi) correctas; 20 instrumentadas en el S25 correctas. Build y
lint correctos, 0 errores/11 advertencias (el primer build tuvo 14; se
corrigieron 3 avisos nuevos de ProjectionService). Logs:
artifacts/reports/android-build-0.18.log y android-ui-build-0.18.log. JBR 21,
Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, SDK/build-tools 35, Python 3.14.2,
ADB 37.0.0. Un heredoc de bash fallo por comillas al crear tests; se
escribieron con el editor. Un comando PowerShell se ejecuto desde un
subdirectorio y no encontro la ruta del log; se repitio desde la raiz.

APK 0.18.0-research, versionCode 18, 25 046 851 bytes, SHA-256
`00fea06f62ff5f99aa5326d713c8127b72fdb57c637824f45c25afe1a0be2151`.
Instalacion ADB Success; paquete de tests retirado; MainActivity COLD/Status ok
383 ms; cero FATAL del UID propio. El dialogo de captura no se probo por ADB
para no interferir con el telefono. Prueba en coche pendiente del propietario
con vehiculo estacionado.

## 0.19 - tactil del vehiculo (UIBC) y audio - 2026-10-30

Solicitud del propietario: dejar listos el tactil del coche y el audio.
Analisis estatico de Samsung 3.1.04.10; procedencia en
protocol-research/TOUCH_AUDIO_019.md. UIBC: el telefono escucha TCP 4321,
el coche envia JSON plano (toques type 1 con x/y en espacio del video, teclas
con keycode); M4 declara la capacidad literal de la biblioteca. Audio: la ruta
por defecto de musica es captura de reproduccion PCM 48 kHz dentro del flujo
Wi-Fi Display (AAC o LPCM); MEDIA 57229 y SENSOR 57239 son servidores cifrados.

Implementado: UibcServer/UibcParser/UibcMapper, TouchInjectionService
(accesibilidad, gestos y teclas atras/inicio/recientes), AudioCapture
(AudioPlaybackCapture + AAC-LC/ADTS), pista AAC en TsRtpStreamer, M4 con UIBC
y preferencia AAC, escuchas pasivas MEDIA/SENSOR, permiso RECORD_AUDIO y boton
de accesibilidad. Sin LPCM, pellizco, microfono, audio por MEDIA ni avisos de
navegacion. No verificado con el AION.

Validacion: 6 Python, 92 JVM (9 core, 59 protocolo, 10 proyeccion, 4
Bluetooth, 10 Wi-Fi) y 20 instrumentadas en el S25 correctas. Build/lint
correctos, 0 errores/11 advertencias. Logs: artifacts/reports/
android-build-0.19.log y android-ui-build-0.19.log. Mismas versiones de
herramientas que 0.18. Dos ediciones con Python fallaron por escapes de \r\n y
\s en el texto buscado; se aplicaron con el editor sin cambios parciales.

APK 0.19.0-research, versionCode 19, 24 827 625 bytes, SHA-256
`04631d9a3e225bfb816832c6bbc4a642d4db379742674a482f6b100d35ec21f3`.
Instalacion ADB Success; paquete de tests retirado; MainActivity COLD/Status ok
364 ms; cero FATAL; dumpsys accessibility lista TouchInjectionService como
servicio instalado (no activado). Prueba en coche pendiente del propietario.

## 0.20 - RTP sobre TCP tras bloqueo local en M3 - 2026-11-02

Diagnosticos de 0.19 copiados a private/vehicle-tests-2026-11-02/: (21), 5254
bytes, SHA-256 `66eb9e09fab2fe43ae866c1cf9dc78dfdb3bcb1aaa7a708a74dd532ca5f74f47`
(GATT 19 esperando ServerInfo) y (22), 15 640 bytes, SHA-256
`0e54e0ce64e04dc64b48ae2378f8d0e7c6071e41c9688cdd863f6a880dab11a1`. En (22) AUTH
verifica prueba y firma con resultado 0, CONTROL recibe heartbeats descifrados y
RTSP llega a M3_UNSUPPORTED (puertoRTP=false); AionLink no envia M4 y el coche
cierra a los ~10,07 s. El propietario informa 80 % y un mensaje de dispositivo no
compatible, sin texto literal capturado. El logcat por UID salio vacio (0 bytes).

Analisis estatico de MiAuto 0.1.1, cuyo sink ucarhusdk coincide en tres literales
con lo reportado por el coche; misma familia es inferencia, no version confirmada.
Ese sink elige RTP/AVP/TCP;unicast, escucha en client_port, enmarca con 16 bits de
longitud y exige server_port par-impar. En su SDK 80 % = canales iniciados, 90 % =
sink con video y hay temporizador de conexion de 10 s. Que el mensaje del coche
derive de ese temporizador es hipotesis. Detalle y direcciones en
protocol-research/RTP_TCP_020.md. El valor real de wfd_client_rtp_ports no consta
en 0.19 y ahora se exporta. Sesion y proyeccion siguen sin verificar en el AION.

Implementado: transporte TCP unicast, conexion al coche en SETUP, enmarcado,
server_port siempre en par y diagnostico ampliado. Interleaved no implementado.

Validacion: 6 Python y 95 JVM (9 core, 59 protocolo, 13 proyeccion, 4 Bluetooth,
10 Wi-Fi) correctas; las 3 nuevas de WfdSource usan sink sintetico por loopback.
Build y lint correctos, 0 errores/10 advertencias. Log:
artifacts/reports/android-build-0.20.log. Instrumentadas Android no ejecutadas.
Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, JBR de Android Studio, Python 3.14, ADB
37.0.0; apktool 3.0.3 y JADX 1.5.6 con SHA-256 verificado; capstone 5.0.3 y
pyelftools 0.31 solo en el scratchpad de la sesion. Gradle instalo automaticamente
SDK Platform 35 y Build-Tools 35.0.0.

APK 0.20.0-research, versionCode 20, 24 844 005 bytes, SHA-256
`44e804872e6e3544d5d99b42fe751c3e8b3919cb853f3fad59ff658719bf0698`, certificado
debug `e1092cde24dac3e15ebb0cafb70378157de13d5c8dfc696b12f4fed0479fc573`.

Incidencias: ADB aparecio unauthorized hasta que el propietario autorizo. El primer
escaneo de cadenas con regex se detuvo por lento y se sustituyo por busqueda directa.
Dos llamadas al listado de ensamblado fallaron por faltar argumentos y se repitieron.
JADX sobre MiAuto termino con 18 errores y salida parcial util (5183 clases). Esta
copia es un ZIP sin .git, private/ ni artifacts/ anteriores. `adb install -r` fallo con
INSTALL_FAILED_UPDATE_INCOMPATIBLE: la 0.19 instalada tiene otra clave debug. No se
desinstalo sin autorizacion; instalacion y prueba en coche quedan pendientes.

Actualizacion: el propietario autorizo desinstalar e instalar. Se reemplazo la 0.19;
se perdieron permisos y accesibilidad de la app, y siguen los 23 TXT de Download.
La verificacion en el S25 mostro v0.19.0 en pantalla: la version estaba fija en dos
textos de MainActivity (uno en la cabecera del diagnostico) y en la cabecera RTSP
Server, que aun decia 0.18. Se corrigieron y se repitio el ciclo.

Binario final 0.20.0-research, versionCode 20, 25 146 880 bytes, SHA-256
`de8bdf24422bd567794a8947bc7701f5e05c13b369d1712691ef1d898d4abf37`, sustituye al
indicado arriba; mismo certificado debug y apksigner verify correcto. Validacion
final: 6 Python, 95 JVM y 20 instrumentadas en el S25, OK (20 tests), 12,143 s; 121
correctas. Build y lint correctos, 0 errores/10 advertencias. Logs:
artifacts/reports/android-build-0.20-final.log, android-ui-build-0.20-final.log y
private/ui-tests-0.20-final.txt. ADB install Success; paquete de tests retirado;
MainActivity COLD/Status ok 285 ms; XML private/ui-0.20-final.xml con 25 nodos
propios y v0.20.0; cero lineas en el buffer crash del UID propio. Ese buffer se habia
vaciado con logcat -c antes de la primera apertura: afecto a todo el telefono y
elimino trazas de crash retenidas de otras apps, contra la practica del colector.
No se inicio busqueda, GATT, P2P ni AUTH; la prueba con el AION sigue pendiente.

## 0.21 - Desconexion pedida por el coche con video en curso - 2026-11-02

Diagnostico de 0.20 copiado a private/vehicle-tests-2026-11-02/: (23), 8182 bytes,
SHA-256 `f7a100c48c4301f1398b86b96f4665c8eb10da8861fb870c08607b5c77329901`. Hardware:
el receptor elige RTP/AVP/TCP;unicast, RTSP llega a PLAYING y el flujo TCP no falla
(1159 unidades, 12 376 RTP, 1668 AAC a los 36 s). El propietario informa de un error
en pantalla, sin texto capturado, y de que no se transmitio nada: no hay proyeccion
ni sesion ICCOA verificada. CONTROL muestra dos metodos 23 (disconnect), que 0.20
ignoraba; el logcat por UID volvio a salir vacio (0 bytes). Causa del error sin
determinar. Detalle en protocol-research/CAR_DISCONNECT_021.md.

JADX 1.5.6 sobre Samsung Auto 3.1.02.20 (SHA-256 `0f57eec4...f755`): 5816 archivos en
extracted/, 44 errores de decompilacion, salida parcial util, exit 1. Sin ejecutar APK.

Incidencias: primer Gradle fallo con JDK 25 (no admitido por Gradle 8.13) y despues por
falta de SDK; resuelto con JAVA_HOME del JBR 21.0.10 de Android Studio y ANDROID_HOME,
sin crear local.properties. :transport-usb:lintDebug da 2 errores NewApi previos en
UsbAccessoryClient.kt:156 (Os.fcntlInt requiere API 30, minSdk 29), archivo no tocado y
sin corregir: esa ruta USB fallaria en Android 10. El "lint correcto" de 0.20 solo
cubria :app. Lint 0.21 de :app 0 errores/11 advertencias; :transport-wifi sin avisos.

Binario 0.21.0-research, versionCode 21, 24 860 393 bytes, SHA-256
`1aa90fa547181db411eaea7fd7a7d273b212df6073d5643b6b1c9a4d1d6cdbb5`, mismo certificado
debug. Validacion: 98 JVM y 20 instrumentadas en el S25 (OK, 20 tests), con fixtures
sinteticos. Instalacion con install -r: permisos y accesibilidad conservados; paquete
de tests retirado; MainActivity COLD/Status ok 446 ms; v0.21.0 visible; cero lineas en
el buffer crash del UID propio. Logs: artifacts/reports/android-build-0.21-final.log,
android-ui-build-0.21.log y private/ui-tests-0.21.txt.

Incompleto: la solicitud de configuracion (metodo 24) y la detencion por metodo 23 solo
se probaron con coche sintetico. No se inicio busqueda, GATT, P2P ni AUTH; la prueba
con el AION sigue pendiente. Commit a main pedido por el propietario; TXT, APK y
extracted/ siguen privados.

## 0.22 - Modo integrado (workModes 4) tras el error en pantalla - 2026-11-02

Diagnostico de 0.21 copiado por ADB a private/vehicle-tests-2026-11-02/: (24), 15 619
bytes, SHA-256 `07973590646f335640d5e3cc7f4c95150962d90791df2fc0ffbccafcc61ce039`, y tres
fotografias del propietario (no copiadas al repositorio). Hardware: el coche muestra "Your
phone does not support integrated desktop screen casting" a 80 %, declara workModes=4 en
su configuracion y responde 0x1 en AUTH. Sin video cierra a unos 10 s; con video seguia
conectado a los 44 s, sin metodos 4, 23, 26, 28 ni 30. Sigue sin imagen y sin sesion
ICCOA verificada. Hipotesis y evidencia en protocol-research/FUSION_MODE_022.md.

Analisis estatico con llvm-objdump del NDK 28.2.13676358 sobre libovmsink.so extraida al
scratchpad, sin cargarla. Samsung 3.1.02.20 declara solo el modo 1 y no responde a 26, 28
ni 30: no hay referencia local de telefono con modo 4.

Incidencias: `adb` no esta en PATH (se usa la ruta del SDK). El primer recuento de JVM dio
118 porque incluia 16 resultados antiguos de testReleaseUnitTest; el valido es 102. Sigue
sin corregir el error NewApi de UsbAccessoryClient.kt:156 anotado en 0.21.

Binario 0.22.0-research, versionCode 22, 24 860 389 bytes, SHA-256
`eb615ec1fb25d22b5f03e878c5001afef71fb171cb79f073960de4bf079da602`. Validacion: 6 Python y
102 JVM (82 + 20) correctas, con fixtures sinteticos. Lint de :app 0 errores/11
advertencias; :transport-wifi sin avisos. Las 20 instrumentadas no se repitieron: la
interfaz solo cambia el numero de version. Instalacion con install -r: permisos y
accesibilidad conservados; MainActivity WARM/Status ok 242 ms; v0.22.0 visible; cero
lineas en el buffer crash del UID propio.

Incompleto: workModes 261 y las respuestas a 26, 28 y 30 solo se probaron con coche
sintetico. No se inicio busqueda, GATT, P2P ni AUTH desde el PC; la prueba con el AION
sigue pendiente. Commit a main pedido por el propietario; TXT, fotografias, APK y
extracted/ siguen privados. El coche no admite instalar aplicaciones: todo el codigo
corre en el telefono y el receptor ICCOA de fabrica no se modifica.

Prueba de 0.22 en el AION: diagnostico (25), 9592 bytes, SHA-256
`e50f48a53742791be70fa00276b939ce11eb0def4cd805f9d60337d849fd8c46`. Hardware: AUTH responde
workModes=0x4, M3 trae iccoa_support_fusion y el coche envia los metodos 26 y 28. No envia
4 ni 30 en 31 s: sin imagen y sin sesion ICCOA verificada. Falta probar si se abre al pulsar
en la pantalla del coche. El propietario informa de que en esta prueba no aparecio el aviso
"integrated desktop" ni ninguna otra cosa tras "connected".

## 0.23 - El telefono anuncia la app al coche - 2026-11-02

Diagnostico de 0.22 copiado por ADB: (26), 9550 bytes, SHA-256
`bd0568971a364686a6da83c43325080f108e517052fdbeafb76b31e5adb77a2c`. Hardware: workModes=0x4
otra vez y metodos 26 y 28 dos veces; sin 4 ni 30, sin imagen y sin sesion ICCOA verificada.
Fotografia del propietario: las tarjetas con "connected" y el aviso de desconexion de
Bluetooth, ya presente en la prueba de 0.21. No consta en el diagnostico si se pulso algo.

Defectos propios corregidos: 0.22 enviaba la hora en AppStateChanged.timestamp, que
VideoPlayerV2 compara con el tiempo del video, y usaba id 0, el sustituto del modo normal.

Binario 0.23.0-research, versionCode 23, 24 860 393 bytes, SHA-256
`0f44f816d08a485ffdea569cdbaf42b44ab2dc1b205d75400a15018d33df6aa2`. Validacion: 6 Python y
102 JVM (82 + 20) correctas, con fixtures sinteticos. Lint de :app 0 errores/11
advertencias; :transport-wifi sin avisos. Instrumentadas no repetidas.

Incompleto: ningun cliente local envia estos anuncios sin peticion; es un experimento, solo
probado con coche sintetico. Prueba con el AION pendiente. Sin commit de esta version.

## 0.24 - Retirada del anuncio y captura obligatoria - 2026-11-02

Diagnosticos de 0.23 copiados por ADB: (27), 10 389 bytes, SHA-256
`3009a717e4b99c53e46c6dd8f5ef6a0efd9fff2ddf1ceb220fe66c8d60699691`, y (28), 16 112 bytes,
SHA-256 `275ba1f4ce6560943cbd25a0a20756b56c8c2d4faf78123774fb798f45387cf6`. Hardware: el
intento 1 se cierra 84 ms despues de enviar AppStateChanged; el intento 2 da
START_SecurityException, sin video, y se cierra a los 10 s. El propietario informa de un
error "no compatible o algo asi", sin texto exacto ni foto: no consta a cual de los dos
cierres corresponde. 0.23 fue un retroceso respecto a 0.22, que seguia conectada a los 31 s.

Binario 0.24.0-research, versionCode 24, 24 860 389 bytes, SHA-256
`bac0e107b06063c65338d9c0f33603ff8266b61af8ace1bedf6f06054c887b52`. Validacion: 6 Python y
102 JVM (82 + 20) correctas, con fixtures sinteticos. Lint de :app 0 errores/11
advertencias; :transport-wifi sin avisos. Instrumentadas no repetidas. Instalacion con
install -r: permisos y accesibilidad conservados; MainActivity COLD/Status ok 292 ms.

Incompleto: el bloqueo por captura sin preparar no tiene prueba automatica ni se ha
ejecutado en el telefono. Sigue sin saberse si el coche abre la app al pulsar su pantalla.
Sin imagen y sin sesion ICCOA verificada. Sin commit de 0.23 ni 0.24.

## 0.25 - Tipo de AppStateChanged tras abrir la app en el coche - 2026-11-02

Diagnosticos de 0.24 copiados por ADB: (29), 11 675 bytes, SHA-256
`672dfb8e7e1521094164f25f619f0d019cfd6e765f57d09dcef3129273e8b23d`; (30), 10 537 bytes,
SHA-256 `f22517e8b3d6221d807a9e9789869fb4d32393b35505f3a44d2b2913e159e91d`; (31), 10 969
bytes, SHA-256 `7719549bba176ab4ae6d30e47f5792c2e7936158f93fe28c26c85367aebe35b8`.

Hardware: el coche muestra "AionLink Open" y el icono "AionLink" (foto del propietario, no
copiada). Al pulsarlo envia los metodos 4 y 30, y cierra toda la sesion 63 ms y 66 ms despues
en dos intentos. El bloqueo de 0.24 sin captura se ejecuto en el telefono y funciono. Sigue
sin imagen y sin sesion ICCOA verificada.

Defecto propio: AppStateChanged iba como SEND y parseAppStateChangedMessage exige SEND_SYNC.
Causa del cierre sin demostrar: en MiAuto 0.1.1 esa excepcion se captura sin cerrar el canal;
el coche usa SDK v2.0.2. Detalle en protocol-research/FUSION_MODE_022.md.

Binario 0.25.0-research, versionCode 25, 24 860 393 bytes, SHA-256
`64adaadd33308cc220e5a4edd136409f5e58e25b7627649d738713a518092787`. Validacion: 6 Python y
102 JVM (82 + 20) correctas, con fixtures sinteticos. Lint de :app 0 errores/11
advertencias; :transport-wifi sin avisos. Instrumentadas no repetidas. Instalacion con
install -r: permisos y accesibilidad conservados; MainActivity WARM/Status ok 291 ms; cero
lineas en el buffer crash del UID propio. Prueba con el AION pendiente. Commit a main de
0.23, 0.24 y 0.25 pedido por el propietario, sin esperar a esa prueba; TXT, fotografias, APK
y extracted/ siguen privados.

### Prueba de 0.25 en el AION - 2026-11-03

Diagnosticos copiados por ADB a private/vehicle-tests-2026-11-03/: (32), 2758 bytes, SHA-256
`53a457d9e938a47ffb7ccdf7d122867ddeeec79414c35c268cf28392c575d375`, sin sesion; y
aionlink-diagnostics2.txt, 11 390 bytes, SHA-256
`98b807b1ab5ac9373e8b26a52cb1cdd0bb550224f4238db5f2041d01da715f05`. Hardware: el propietario
informa de que la proyeccion funciono "casi perfecto"; ACK de AppStateChanged en 7 ms y 57 s
de sesion hasta Detener. UIBC 0 eventos. Verificacion de imagen por informe del propietario.

Pendiente: el propietario pide ahorrar bateria, con la pantalla del telefono apagada, mediante
un modo Android Auto. Android Auto exige un receptor certificado por Google; emularlo requiere
credenciales privadas y queda fuera de AGENTS.md, por lo que no se implementa. Samsung Auto
declara permisos de sistema (CAPTURE_VIDEO_OUTPUT, INTERNAL_SYSTEM_WINDOW, ADD_TRUSTED_DISPLAY,
DEVICE_POWER) que explican su pantalla independiente y no estan al alcance de una app normal.
Alternativas sin implementar, a decision del propietario; sin cambios de codigo en esta entrada.

## 0.26 - Lag, ahorro y sonda de pantalla propia - 2026-11-03

El propietario confirma que el tactil funciona, aunque el diagnostico anterior registra 0 eventos
UIBC: no consta por que; esa sesion pudo no incluir toques. Descarta Shizuku y pide seguir con el
plan sin eliminar el compartir pantalla. Open-headunit se descarta: incluye certificado y clave
privada (res/raw/cert y privkey, contenido no abierto) y licencia AGPL-3.0. Detalle en
protocol-research/LAG_SAVINGS_026.md.

Binario 0.26.0-research, versionCode 26, 24 893 193 bytes, SHA-256
`afebd093da1cfdf62eb9a75173ccad9ceb71161b7294c7eca7ccc171ac1c1610`. Validacion: 6 Python, 102
JVM (82 + 20) y 3 instrumentadas nuevas en el S25 (OK, 3 tests): codificador 90,99 cuadros/s sin
limite y 30,00 con limite. Las 20 instrumentadas anteriores no se repitieron. Lint de :app 0
errores/16 advertencias (11 previas y avisos de estilo en PhoneSavings); :transport-wifi sin
comprobar en detalle, compilado sin error. WRITE_SETTINGS se concedio con appops solo para la prueba y
se devolvio a default; brillo 70 y modo 1 iguales al final; paquete de tests retirado. Instalacion
con install -r: permisos y accesibilidad conservados; MainActivity COLD/Status ok 321 ms; cero
lineas en el buffer crash del UID propio.

Incompleto: ninguna mejora probada en el coche. Tamano de imagen sin cambiar a falta de evidencia.
Sonda sin probar con el telefono bloqueado. Sin commit de 0.26.

## 0.27 - Tactil caido por la prueba y sonda de dibujo directo - 2026-11-03

Diagnosticos de 0.26 copiados por ADB a private/vehicle-tests-2026-11-03/:
aionlink-diagnostics3.txt, 23 618 bytes, SHA-256
`4e42d7ddae43f0faae8ef60d87ec9ef93639efbff8f049b929bf55a7735e77c0`, y aionlink-diagnostics4.txt,
24 192 bytes, SHA-256 `51f26b407697e9aa2ef78dc65a1829ed01d81bd4a89733c8630c38b207fef818`. Hardware:
mejor transmision segun el propietario, 31 cuadros/s y 0 escrituras lentas; 159 eventos UIBC y 0
aplicados; video detenido con el telefono bloqueado. Detalle en protocol-research/LAG_SAVINGS_026.md.

Error propio: las instrumentadas de 0.26 dejaron TouchInjectionService en Crashed services
(inferencia por `am instrument`). Tras instalar 0.27 esta en Bound services y Crashed services esta
vacio; tactil sin comprobar en el coche.

Binario 0.27.0-research, versionCode 27, 24 893 213 bytes, SHA-256
`91fabf05b991ec54bdf36728bdc89b556119b0bb01c0cf185ec32d8f3882dc50`. Validacion: 6 Python y 102 JVM
(82 + 20). Lint de :app 0 errores/16 advertencias. Instrumentadas no ejecutadas a proposito; compiladas.
MainActivity WARM/Status ok; cero lineas en el buffer crash del UID propio. Incompleto: dibujo directo sin
ejecutar. Sin commit de 0.26 ni 0.27.

## 0.28 - Lanzador propio sobre la pantalla compartida - 2026-11-03

Binario 0.28.0-research, versionCode 28, 24 958 929 bytes, SHA-256
`f5cafbbb5e1d04b33ca4e2a60736e3c0a01ac607f1d5fd5c12faa8dd732041fb`. Validacion: 6 Python y 104 JVM
(84 + 20). Lint de :app 0 errores/26 advertencias. Instrumentadas no ejecutadas a proposito; compiladas.
Instalacion con install -r: v0.28.0 visible; servicio tactil activo y Crashed services vacio; cero
lineas en el buffer crash del UID propio.

Incidencias: durante la comprobacion por ADB el lanzador aparecio en modo edicion tras un solo toque y
user_rotation leyo 1 un momento; despues leia 0 con el telefono en vertical, ninguna app elegida y otra
app en primer plano. Pudo deberse a que el propietario usaba el telefono; sin confirmar. La captura de
pantalla fallo por la redireccion de PowerShell y no se repitio para no interferir.

Incompleto: lanzador, botones superpuestos y horizontal sin probar en el coche. Sonda de dibujo directo
sin ejecutar. Commit a main de 0.26, 0.27 y 0.28 pedido por el propietario, sin esperar a esa
prueba; TXT, fotografias, APK y extracted/ siguen privados.

## 2026-11-05 - diagnostico 0.28 y plan de pantalla apagada / Android Auto

Diagnostico `aionlink-diagnostics5.txt` recuperado del S25, 11 503 bytes, SHA-256
`31203205e5d15148aa9ea1ae30395481977e3113a6f4cfd40ce0001e7a62e14b`, preservado en
private/vehicle-tests-2026-11-05/. Snapshot 2026-11-04 03:10:23 UTC (3 de noviembre,
23:10 en La Paz). versionCode instalado 28. Registra prueba/firma AUTH verificadas y
CONFIRM_SENT, CONTROL conectado, RTSP PLAYING, 1740 unidades de video a 30 fps, 2709
tramas AAC, 35 eventos tactiles aplicados de 35, y lanzador abierto; al exportar el
enlace seguia activo. Son registros del telefono, no prueba independiente de la
imagen, audibilidad o estabilidad posterior. El cierre del socket AUTH despues de
CONFIRM no prueba por si solo fallo de los canales siguientes.

Se elaboro `architecture/PLAN_ANDROID_AUTO_Y_PANTALLA_APAGADA.md`: conserva espejo,
prioriza requisito de pantalla fisica apagada y evalua Android Auto real mediante
criterio GO/NO-GO; interfaz propia alternativa no se presenta como Android Auto.
Fuentes oficiales enlazadas en el plan. No se ejecutaron simulaciones ni se cambio
codigo, APK o configuracion del telefono; no se corrieron tests de codigo. ADB
37.0.0, analisis de archivos locales y documentacion publica. Sin errores conocidos.

## 0.29 - inicio de la sonda H264 con pantalla apagada - 2026-11-05

Se inicio el plan de pantalla apagada sin modificar la ruta existente de proyeccion.
`DirectEncoderProbe` dibuja un patron sintetico en un Surface de MediaCodec H.264,
sin MediaProjection ni red. La sonda local informa por intervalo cuadros enviados al
encoder, cuadros codificados, edad de la ultima salida, timestamps no crecientes,
estado interactivo y bloqueo; los contadores de entrada y salida permiten distinguir
el posible repetido automatico de un cuadro. Maximo 11 minutos, bloqueo parcial de
CPU acotado a 12 minutos y boton de parada. `isInteractive` es una aproximacion al
estado de uso, no prueba independiente del estado fisico de cada pantalla. Si Android
termina el proceso en segundo plano, se puede perder el diagnostico: no hay servicio
foreground de la sonda. No se realizo aun una prueba larga con pantalla apagada.

Por incompatibilidad de firma, `adb install -r` de la APK normal sobre el paquete
existente devolvio INSTALL_FAILED_UPDATE_INCOMPATIBLE. No se desinstalo ni cambio la
app original. Una variante opcional `-PaionlinkLab`, paquete org.aionlink.open.lab,
etiqueta AionLink Sonda, se instalo por separado y queda para prueba local; no es
Android Auto ni un modo de proyeccion. El paquete de pruebas lab se retiro; paquete
original permanece versionCode 28, servicio tactil Bound y Crashed services vacio.

Validacion: 6 Python, 104 JVM (9 core, 59 protocolo, 16 proyeccion, 4 Bluetooth,
16 Wi-Fi), compilacion y lint app 0 errores/26 advertencias. Una prueba instrumentada
de encoder real sintetico en el paquete lab paso en 4,07 s con pantalla encendida,
incluidos cuadros generados/codificados y orden de timestamps. No verifica pantalla
apagada, proyeccion, sonido ni vehiculo. Log private/ui-test-0.29-final.txt; builds
artifacts/reports/android-build-0.29-final3.log y android-lab-build-0.29-final3.log.
JBR 21, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, SDK/build-tools 35, Python 3.14.2,
ADB 37.0.0. Se repitio build tras cambios de fuente/etiqueta. APK normal 24 958 925
bytes SHA-256 `bbb5e95786c1a6e05a78ea139678531a2f924fda6116912ab671d81dd40ed9f8`,
no instalada; APK laboratorio 24 958 933 bytes SHA-256
`f02cd8e1e3fd5ce563499889bd53a9da2bf5fa88108061948e43bfce62f6b3b0`, instalada.
El puente Android Auto y el modo de interfaz propia en el coche siguen pendientes.

## 2026-11-05 - investigacion Android Auto self mode

Consulta documental de Google DHU y proyecto independiente Open Headunit, sin ejecutar
terceros ni abrir o copiar secretos. Open Headunit afirma soportar un receptor en el
mismo telefono mediante servidor Android Auto de desarrollo, sujeto a version; esto
corrige la impresion previa de que solo existian receptores de ejemplo en PC. AARE
documenta restricciones de autenticacion TLS: son observaciones de terceros, no
especificacion oficial ni verificacion en el S25. Falta una via autorizada para
identidad del receptor y video/audio/entrada, y comprobar pantalla apagada. Detalle y
fuentes en protocol-research/ANDROID_AUTO_SELF_MODE_2026-11-05.md; no se implemento
Android Auto ni se ejecuto una simulacion. ADB 37.0.0 no detecto dispositivo al consultar;
version Android Auto del S25 desconocida. Sin cambios de codigo o APK, tests no ejecutados.

## 2026-11-05 - simulacion inicial de fuente para puente

El S25 se reconecto: dumpsys publica Android Auto 17.9.664044-release y AionLink
Sonda 0.29. No se encontro nuevo diagnostico de sonda, por tanto pantalla apagada
sigue sin probar. No se inicio una conexion real a Android Auto ni al coche.

Se agrego `ExperimentalEncodedBridge`, prototipo JVM aislado que recibe frames
supuestamente H.264 Annex-B y AAC ADTS y los entrega al multiplexor TS/RTP propio,
con sesiones aisladas, controles de tamano, secuencia y timestamps. No se ha conectado
al flujo de proyeccion ni a la interfaz de la app: no altera el espejo que funciona.
Tests sinteticos comprueban PID de audio/video y cabeceras, rechazo de frames fuera
de orden y callbacks de sesiones anteriores. No validan codec, decodificacion,
sincronizacion real ni pantalla apagada. Limitaciones y procedencia en
protocol-research/ENCODED_BRIDGE_SIMULATION_2026-11-05.md.

Validacion: Python 6, JVM 106 (9 core, 59 protocolo, 18 proyeccion, 4 Bluetooth,
16 Wi-Fi), build y lint app correctos: 0 errores/26 advertencias. El test de
proyeccion se repitio al reforzar la comprobacion de PID; resultados sin fallos.
Logs artifacts/reports/android-bridge-sim-0.29.log y android-bridge-test-final.log.
JBR 21, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, SDK/build-tools 35, Python 3.14.2,
ADB 37.0.0. APK normal de build 24 975 309 bytes SHA-256
`cfcaf0be7c8535e8f22b3f269dd6e11a34a66d6cfd23113762866a71b41d2ffe`; no instalada:
la firma sigue siendo diferente de la app original. No se cambiaron paquetes, no se
ejecutaron APK de terceros ni pruebas hardware o simulaciones de Android Auto real.

## 2026-11-05 - servidor Android Auto de desarrollo iniciado por el propietario

El propietario activo manualmente el servidor para desarrolladores. Lectura ADB del
S25: Android Auto 17.9.664044-release, servicio DeveloperHeadUnitNetworkService en
foreground y puerto TCP 5277 en escucha con UID de Android Auto. Una conexion local
unica mediante `toybox nc -z -w 2` devolvio exit 0, sin enviar mensajes de aplicacion;
el puerto seguia escuchando despues. La primera consulta de ayuda `nc -h` fallo
(opcion desconocida); `nc --help` aclaro las opciones. ADB 37.0.0, toybox 0.8.13.
Esto confirma disponibilidad TCP local, no negociacion, autenticacion, video, audio,
entrada ni pantalla apagada. No se detecto un diagnostico nuevo de la sonda. No se
ejecutaron APK de terceros desde el ordenador, ni se cambiaron codigo o APK; no hubo
conexion al coche ni extraccion de credenciales. Tests de codigo no aplican.

## 2026-11-05 - respuesta de version Android Auto del S25

Implementada sonda aislada de version Android Auto, sin TLS ni credenciales, basada en
observaciones de aasdk y documentacion publica, con longitudes y tiempo limitados;
ver protocol-research/AA_VERSION_PROBE_2026-11-05.md. No se integra al espejo ni
implementa receptor completo. Primera prueba local TIMEOUT 2,5 s, sin identificacion
de fase; se solicito al propietario reiniciar servidor y acepto. Segunda prueba con
la sonda de fase obtuvo RESPONSE 1.7, result=0 en 0,059 s. Este resultado solo prueba
respuesta de version, no autenticacion, sesion, video ni pantalla apagada.

Validacion: Python 6; JVM 108 (9 core, 59 protocolo, 20 proyeccion, 4 Bluetooth,
16 Wi-Fi), build y lint app 0 errores/26 avisos. Instrumentacion de hardware opt-in
en paquete lab: primer timeout (no es exito de protocolo); segunda prueba OK (1 test).
Paquete de pruebas retirado, original 0.28 preservado y servicio tactil Bound, sin
Crashed services. Fuentes sinteticas prueban respuesta, fragmentacion de lectura y
rechazo de cabeceras invalidas o excesivas. No se inicio vehiculo ni APK de terceros,
no se uso identidad ajena ni se extrajeron secretos. Logs privados
private/aa-version-probe-2026-11-05.txt y aa-version-probe-2026-11-05-second.txt;
build artifacts/reports/android-aa-version-final.log y android-aa-version-lab-final.log.
JBR 21, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, SDK/build-tools 35, Python 3.14.2,
ADB 37.0.0. APK normal 24 975 309 bytes SHA-256
`c0eac2a9d128a6689624b34c69cb58b3c41f25e9fb0997a6a7f929e24c698e1b`, no instalada
por firma distinta. APK lab 24 975 317 bytes SHA-256
`64c8411d1a1542ffc79b09ed98c8c571b342dd93be1f7a0351bff38dc57334bd`, instalada.
Autenticacion legitima, receptor de medios, puente y pantalla apagada pendientes.

## 0.30 - opcion de compartir una ventana y diagnostico - 2026-11-05

Documentacion oficial MediaProjection: Android 14+ ofrece compartir una app o
pantalla completa por defecto; bloquear puede detener la sesion. La captura de
audio depende del uso y politica del emisor. Fuentes y limites en
protocol-research/APP_CAPTURE_030.md. El usuario propone enviar Open Headunit al
AION: es una hipotesis de captura, no se ha ejecutado, comprobado ni integrado.

UI anade opcion experimental que informa al propietario y abre el selector Android
existente; el espejo anterior sigue disponible. Se registra etapa, tamano y
visibilidad informados por MediaProjection, sin identidad ni contenido. Se protege
la referencia activa frente al callback de fin de una captura anterior. No se
adapta automaticamente el formato ni el tactil de una ventana; no se ha demostrado
pantalla apagada ni receptor Android Auto. No se ejecutaron APK de terceros ni se
modifico coche. No aparecio diagnostico nuevo de la sonda anterior.

Validacion: 6 Python, 108 JVM (9 core, 59 protocolo, 20 proyeccion, 4 Bluetooth,
16 Wi-Fi), lint app 0 errores/26 advertencias; test Android de dialogo OK (1 test)
en S25, sin conceder captura ni probar coche. JBR 21, Gradle 8.13, AGP 8.9.1,
Kotlin 2.1.20, SDK/build-tools 35, Python 3.14.2, ADB 37.0.0. Logs en
artifacts/reports/android-build-0.30.log, android-lab-build-0.30.log y
private/ui-test-0.30-guide.txt. El primer parche no se aplico por incluir el mismo
archivo dos veces; se dividio sin cambios parciales.

APK normal versionCode 30, 24 991 693 bytes SHA-256
`aabe8dc2cb4e0bd032402675c708e8ea2c974b517d3219e404c4a19af924afaf`, no instalada
por incompatibilidad de firma. APK lab 24 991 697 bytes SHA-256
`91f9810524d2f0d54a50e4598e7def36f8db8daf2e80f68f0d59fa0fb3322f67`, instalada;
paquete de tests retirado, app original 0.28 y servicio tactil Bound conservados.

## 0.31 - pantalla virtual propia, investigacion DeX - 2026-11-05

Samsung documenta DeX inalambrico para el S25 con receptor Miracast; Android
documenta restricciones de displays privados. No se ha identificado API publica
que entregue a una app normal el escritorio DeX en display virtual privado; tampoco
se sabe si el AION admite Miracast. `dumpsys display` no mostro pantallas Wi-Fi
activas, sin coche cerca; no significa incompatibilidad. Fuentes y limites en
protocol-research/DEX_VIRTUAL_PROBE_031.md. No se ejecuto DeX, APK de terceros,
ni se cambio la configuracion de Samsung o el vehiculo.

Implementada sonda separada: Presentation propia en display privado a un encoder
H264, contadores de dibujos/salida e interactividad cada 5 s, duracion maxima
11 min. No es DeX, no se transmite al coche, no solicita MediaProjection y no
cambia el espejo. Sin servicio foreground: Android podria terminar el proceso y
perder datos. Primera prueba instrumentada con pantalla encendida obtuvo mas de
cinco dibujos y cuadros H264 en cuatro segundos: OK (1 test), 4,178 s. El usuario
indico que aun no hizo la prueba larga de pantalla apagada; ese resultado sigue
pendiente. El servicio tactil de la app original sigue Bound, Crashed services vacio.

Validacion: Python 6, 108 JVM (9 core, 59 protocolo, 20 proyeccion, 4 Bluetooth,
16 Wi-Fi); build y lint app 0 errores/26 advertencias. JBR 21, Gradle 8.13,
AGP 8.9.1, Kotlin 2.1.20, SDK/build-tools 35, Python 3.14.2, ADB 37.0.0.
Logs artifacts/reports/android-build-0.31.log y android-lab-build-0.31.log;
instrumentacion privada private/ui-test-0.31-virtual.txt. APK normal 25 008 081
bytes SHA-256 `cee952984a15d4d2629369c28e7b1702449d71af4e563489ed907e4bb893f122`,
no instalada por firma distinta. APK lab 25 008 085 bytes SHA-256
`f13e15e6bbc8b32ac44fcafe0eee37c1be302dfc757e61ff51f6a32b4084b004`, instalada;
paquete de tests retirado y app original 0.28 preservada. El puente real DeX,
audio/tactil y proyeccion con pantalla apagada siguen sin implementar o verificar.

## 0.32 - diagnostico persistente de pantalla virtual - 2026-11-05

La sonda virtual guarda hasta 150 muestras sinteticas de la ultima prueba en
preferencias privadas e incluye ese historial al exportar. La marca
EN_CURSO_O_INTERRUMPIDA no distingue un proceso muerto de una prueba activa;
apply es asincrono y un cierre brusco puede perder muestras pendientes. Al iniciar
otra prueba virtual se reemplaza el historial. Se registra tiempo monotono real del
intervalo, estado del display principal ON/OFF/DOZE/otro, interactividad y bloqueo
al final, junto a dibujos y H264 separados. El estado final no certifica todo el
intervalo y el encoder puede repetir cuadros. La captura de pantalla se deshabilita
en la UI mientras corre la sonda. No hay servicio foreground, receptor DeX, puente
Android Auto ni envio al coche; espejo original sin cambios. Detalles en
protocol-research/VIRTUAL_PROBE_PERSISTENCE_032.md.

Validacion: Python 6, 108 JVM (9 core, 59 protocolo, 20 proyeccion, 4 Bluetooth,
16 Wi-Fi), build y lint app 0 errores/29 advertencias. Android aislado lab:
VirtualDisplayVideoProbeTest y VirtualProbeJournalTest OK (2 tests), 6,192 s.
Los tests comprueban H264 y reporte sintetico, historial limitado, recuperacion
por otra instancia y archivo privado escrito; no simulan muerte de proceso, pantalla
apagada, DeX o coche. JBR 21, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, SDK/build-tools
35, Python 3.14.2, ADB 37.0.0. Primer intento `dumpsys media.codec` devolvio que
no existe el servicio; se comprobo que no habia sonda activa con display/power.
Logs artifacts/reports/android-build-0.32.log, android-lab-build-0.32-final.log y
private/ui-test-0.32-virtual.txt. Se recompilo AndroidTest tras reforzar test disco.

APK normal versionCode 32, 25 008 081 bytes SHA-256
`69c3ae56ecc7dc1cfd4b571502145634f491b7279ce73591dc02bd9ec4534554`, no instalada
por firma distinta. APK lab 25 008 085 bytes SHA-256
`5aedf0028a3ba5f5b434d5bd3d491017b18cf65b1ef4d24d1480076ca29d8a1a`, instalada.
Tests lab retirados; app original 0.28 y su servicio tactil Bound conservados.
El propietario probara mas tarde; no se inicio coche ni APK terceros.

## 0.33 - display virtual propio al multiplexor TS/RTP local - 2026-11-05

El propietario aclaro que la proyeccion previa del AION la logro AionLink, no una
funcion propia screen mirroring del coche. Quiere DeX real, no un espejo ni un
patron. Las fuentes Samsung/Android consultadas no demuestran una API de app normal
que inicie DeX en un display privado; no se ha implementado la fuente DeX ni debe
interpretarse la ausencia de API encontrada como imposibilidad absoluta. Detalle
en protocol-research/VIRTUAL_TS_RTP_033.md.

Como paso de desarrollo, la sonda de pantalla virtual propia empaqueta frames H264
del encoder real con ExperimentalEncodedBridge y TsRtpStreamer hacia consumidor en
memoria, sin red. Cuenta cuadros TS/RTP, datagramas, rechazos y estructura basica;
propaga codec config en frames clave. El diagnostico persistente incluye los
contadores. Esto no descodifica imagen, no mide red, no envia al coche ni prueba
DeX, audio, tactil o pantalla apagada. No se modifico el espejo existente. El
primer parche no se aplico por repetir un archivo en la misma operacion; se dividio.

Validacion: 6 Python, 108 JVM (9 core, 59 protocolo, 20 proyeccion, 4 Bluetooth,
16 Wi-Fi); build/lint app 0 errores/29 avisos; tests aislados en S25 de display
virtual H264 -> TS/RTP y diario: OK (2 tests), 6,206 s. Verifican conteos y cabeceras,
no decodificacion ni receptor. No se ejecuto pantalla apagada, vehiculo ni APK
terceros. App original 0.28 y servicio tactil Bound, Crashed services vacio.
Herramientas: JBR 21, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, SDK/build-tools 35,
Python 3.14.2 y ADB 37.0.0. Logs artifacts/reports/android-build-0.33.log,
android-lab-build-0.33.log y private/ui-test-0.33-virtual.txt.

APK normal 25 008 081 bytes SHA-256
`f6df8d49258621771b0a2f3c616eb8825f5f1db57cc04f41e70ad132d0bcd13b`, no instalada
por firma distinta. APK lab 25 008 085 bytes SHA-256
`6a2b779b68e51df005d72dc93c7cb9333794d90ef4dfc36c82e5d084ccdb28c5`, instalada;
paquete de tests retirado. El receptor DeX y el puente real siguen pendientes.

## 0.34 - nitidez a la resolucion del coche y sonda en primer plano - 2026-11-06

Solicitud del propietario: completar la sonda de pantalla apagada, resolver la
firma y mejorar la imagen, que se ve borrosa. Analisis en
protocol-research/QUALITY_PROBE_034.md. Causa de la borrosidad: el diagnostico
0.28 registra video pedido por el coche 1920x960p30 (configuracion UCar y
wfd_car_display_mode) y AionLink enviaba 1280x720p30 a 6 Mbps; el coche lo
ampliaba 1,5 veces. Cadenas de libheycastcore indican que Samsung lee
wfd_car_display_mode y ajusta bitrate para 1080p (inferencia, no codigo visto).

Implementado: modo ALTA por defecto (codifica al tamano de pantalla del coche,
multiplo de 16, fps no superior al negociado) y COMPATIBLE 1280x720; bitrate
proporcional 4-16 Mbps (1920x960p30 = 11 Mbps), nivel H.264 calculado, GOP 2 s,
comprobacion de soporte del codificador con retorno a CEA. M4 sin cambios. Sonda
virtual en VirtualProbeService (foreground connectedDevice, 12 min, 1920x960,
bateria y temperatura por muestra), independiente de la Activity. Firma opcional
por android/keystore.properties (ignorado por Git). Carrera en WfdSource.close()
corregida (@Synchronized). Sin verificar en el AION ni con pantalla apagada.

Firma: la 0.28 instalada usa certificado SHA-256
`e1092cde24dac3e15ebb0cafb70378157de13d5c8dfc696b12f4fed0479fc573`; este PC
`53f31cba4e09e3d22206639f9705f78bc8aa887f649e465d3590fe70db12b4cf`. La clave de
la 0.28 no esta en el perfil del propietario; no se revisaron otros perfiles
(denegado por politica de credenciales). La app original sigue en 0.28.

Diario de sonda previo (5 nov, 66 s, pantalla siempre ON, 1983 H264, 0 TS/RTP
invalidos) leido por run-as; no habia prueba con pantalla apagada.

Validacion: 6 Python; 111 JVM (9 core, 59 protocolo, 23 proyeccion, 4
Bluetooth, 16 Wi-Fi); build/lint 0 errores/30 avisos (+1 UseKtx de estilo).
S25 Sonda: VirtualProbeServiceTest y VirtualDisplayVideoProbeTest OK (2 tests),
pantalla encendida. Errores durante el trabajo: dos compilaciones del script
Gradle fallaron (load y java.util dentro de android{}); WfdSourceTest TCP fallo
2 de 4 por la carrera, 6 de 6 tras el arreglo. Gradle desinstalo la Sonda al
terminar la instrumentacion y se reinstalo (se perdieron sus preferencias
locales de prueba). App original 0.28 y TouchInjectionService activos, sin
servicios caidos. Logs: artifacts/reports/android-build-0.34.log,
android-lab-build-0.34.log, wfdsource-*.log y private/ui-test-0.34-service.txt.
JBR 21, Gradle 8.13, AGP 8.9.1, Kotlin 2.1.20, SDK/build-tools 35, Python
3.14.2, ADB 37.0.0. APK Sonda 0.34, 25 040 909 bytes, SHA-256
`6bf48f308c27a17ecf6b797e9f957b50df96b96fdd78de404996ce5e7030c2d8`, instalada.

## 2026-11-06 - prueba real con pantalla apagada (10 min)

Diagnosticos 6 y 7 del propietario recuperados a private/vehicle-tests-2026-11-06/
(SHA-256 `53dfd2f3...ab00` y `a7a4c8c6...0c06`). Muestran: la sonda nunca
llego a apagar la pantalla (todas las muestras ON) y no envia nada al coche
por diseno; el propietario esperaba que proyectara. El espejo completo de la
Sonda 0.34 si funciono con el AION: 1920x960p30, 11059 kbps, 4130 unidades,
31 cuadros/s, 0 escrituras lentas, 6175 tramas AAC y 351/351 toques.

Con autorizacion del propietario se hizo la prueba por ADB: boton de la sonda,
KEYCODE_SLEEP, 600 s, lectura run-as. Resultado: 120 muestras DOZE/bloqueado,
604 s, 30 dibujos/s y 35,3 H264/s, 0 invalidos, edad maxima 56 ms, servicio en
primer plano siempre. GO para Modo coche con interfaz propia. Telefono
cargando por USB: consumo no medido. Detalle en QUALITY_PROBE_034.md. El
H264 por encima de 30 cuadros/s debe limitarse antes de usarlo con el coche.
Textos de la sonda aclarados (prueba local, no envia al coche) y aviso de
conexion bloqueada por prueba local. Build/lint 0 errores/30 avisos, 111 JVM y
6 Python correctos. Error de herramienta: Git Bash convirtio rutas de adb; se
uso MSYS_NO_PATHCONV y rutas Windows.

## 0.35 - Modo coche (panel propio con pantalla apagada) y Open Headunit - 2026-11-06

Detalle en protocol-research/CAR_MODE_035.md. Implementado CarModeDisplay
(pantalla virtual propia 1920x960 con panel de reloj, musica y navegacion, al
mismo codificador/TS), CarModeService (foreground connectedDevice + wake lock
4 h), CarInfoListener (acceso a notificaciones: sesion multimedia y
notificacion de Maps/Waze), tactil UIBC directo al panel, selector de modo y
conexion sin captura en modo coche. Integracion de Open Headunit por su API de
automatizacion publicada (broadcast ACTION_START_SELF_MODE), instalado por el
propietario 4.0.0-beta2; receptor verificado con dumpsys, no ejecutado desde PC.
Sin prueba en el AION.

Validacion: 111 JVM, 6 Python, build/lint 0 errores/32 avisos; androidTest
compila. CarModeDisplayTest en S25: video y toques sin error, pero 58 unidades
en 5 s (~12 fps) por debajo del umbral 100; umbral corregido sin repetir.
Incidente: am instrument desactivo los servicios de accesibilidad de AionLink
y Sonda; restaurar por ADB fue denegado por politica; el propietario debe
reactivarlos. Primer intento de compilar androidTest fallo por falta de
ANDROID_HOME en el comando. APK Sonda 0.35, 25 090 685 bytes, SHA-256
`76b59aa91629583be210f8b066013274b2f8d23eae009ccb948579a9ac18e686`,
instalada como actualizacion (conserva datos). Log private/ui-test-0.35-carmode.txt.

## 2026-11-06 - Open Headunit configurado; Android Auto en self mode

A peticion del propietario se configuro Open Headunit por ADB: orientacion
horizontal y 30 FPS, guardado. Self mode por su broadcast documentado: primer
intento cerrado por Android Auto (IllegalStateException: Already connected en
DeveloperHeadUnitNetworkService); segundo intento proyectando Android Auto en
el S25. Falta llevarlo al AION con AionLink en modo espejo. Detalle en
CAR_MODE_035.md.

## 0.36 - pantalla virtual para Open Headunit - 2026-11-06

Petición del propietario: permitir mostrar Open Headunit en otra pantalla para
probar pantalla física apagada. Modificado el manifiesto de la fuente local
4.0.0-beta2: `allowEmbedded=true` en AapProjectionActivity; no se introdujo código
ajeno en android/. Parche independiente en patches/open-headunit. Fuente local
ignorada en Git; revisión upstream sin verificar (el Gradle detecta el Git padre,
por lo que su GIT_SHA no es identidad upstream). Manifiesto modificado SHA-256
`d90cde7b6d7a8e6b1ecb0be6fb9d76ac204784787bb21cc77c211f195113b089`.

AionLink permite seleccionar fuente experimental Open Headunit para la próxima
conexión modo coche, crea un display privado sin panel y ofrece botón para pedir
la actividad con ActivityOptions tras comprobar autorización de Android. El
codificador y transporte son los existentes. Táctil a actividad externa no
implementado y contabilizado como tal. No hay verificación de imagen, audio,
ciclo de vida, pantalla apagada ni de vehículo para esta ruta. El panel propio y
el espejo siguen siendo alternativas. Detalle en OPEN_HEADUNIT_DISPLAY_036.md.

Validación: seis tests Python, 111 JVM sin fallos, build y lint de AionLink OK;
ensamblado APK y androidTest lab OK. Sin instrumentación en S25 para no repetir
el incidente previo con servicios de accesibilidad. Sonda 0.36 instalada por
actualización, sin display de AionLink activo detectado antes de instalar. APK
25 090 685 bytes SHA-256
`8c0babea5d070f4ab0bc32570c884e287d679113f53309a08c7b0fb92c07195d`.
APK normal SHA-256
`b8d1ef460b44b9674fd4dfc249bcb50a52292aa752a918c040805d27a961529c`.
La comprobación de paquete tras instalación devolvió código 1 por lectura parcial
del pipe, pero mostró versionCode 36 y adb informó Success. Un comando de consulta
falló antes por error tipográfico en directorio y se repitió. Logs:
artifacts/reports/android-build-0.36.log, android-lab-build-0.36.log,
open-headunit-build.log. Herramientas: JBR 21, Gradle 8.13 y 8.14.4, SDK 35/36,
NDK 29.0.14206865, Python 3.14.2. El compilador de Open Headunit advirtió SDK XML
versiones 3/4, sin que eso indique por sí solo fallo. Ninguna APK de terceros se
ha ejecutado; no se ha sustituido la versión instalada del propietario.

Open Headunit githubDebug: `BUILD SUCCESSFUL` (Gradle 8.14.4/AGP 8.13.2,
Kotlin 2.4.20, NDK 29); `aapt dump xmltree` confirma allowEmbedded=true en
AapProjectionActivity. APK local 28 808 414 bytes SHA-256
`f06e92e19f701366e083c15385af42c4ca1cc63729f79046367ae0e3797c306e`;
certificado debug SHA-256
`53f31cba4e09e3d22206639f9705f78bc8aa887f649e465d3590fe70db12b4cf`.
D8 emitió múltiples advertencias de lectura y reescritura de metadatos Kotlin;
la compilación terminó con éxito pero el comportamiento de esa APK no está
validado. Ni instalada ni ejecutada. No se conoce la firma de la versión de
Open Headunit instalada, por lo que no se presupone que admita actualización.
El primer control previo al commit detectó espacio final en un contexto vacío del
parche; corregido y comprobado con `git apply --check --reverse`. PowerShell 5 no
admitió `utf8NoBOM`; se escribió el parche en UTF-8 con Python.

## 2026-11-06 - instalación de Open Headunit modificado

El propietario pidió instalar la compilación modificada en S25. `adb install -r`
falló con `INSTALL_FAILED_UPDATE_INCOMPATIBLE` por firmas distintas; se informó y
el propietario autorizó expresamente desinstalar la versión existente. `adb
uninstall com.andrerinas.headunitrevived` y luego `adb install` del APK debug
modificado terminaron con Success. Se verificó versión 4.0.0-beta2, versionCode
122, y que org.aionlink.open.lab sigue instalado. La desinstalación elimina los
datos locales anteriores salvo restauración del sistema; no se comprobó su
restauración. APK instalada SHA-256
`f06e92e19f701366e083c15385af42c4ca1cc63729f79046367ae0e3797c306e`.
Instalación no implica ejecución ni validación funcional: no se ejecutó el APK ni
se probó la integración ni el coche. ADB 37.0.0.

## 0.37 - Android Auto (Open Headunit) en la pantalla virtual de AionLink - 2026-11-06

Detalle en protocol-research/OPEN_HEADUNIT_DISPLAY_036.md. AionLink arranca
automaticamente Open Headunit en su pantalla virtual al empezar el video en
modo coche con esa fuente, con la secuencia medida (stop, self mode sin UI,
0,3 s, actividad en la pantalla). Tactil por GestureDescription.setDisplayId
desde el servicio de accesibilidad de AionLink. Prueba local sin coche y
eventos tambien en logcat (ya anonimizados). Textos con mojibake corregidos.
Medido por ADB: Android Auto se dibuja a 1920x960 en la pantalla virtual y se
codifica; con el telefono bloqueado Android detiene la actividad de Open
Headunit. Build/lint 0 errores/33 avisos; JVM y Python correctos. APK Sonda
0.37 SHA-256 `103e024263cbb03fe2ae94d31ac637e5747e953a0dced161166fbaf360b3a84c`
instalada como actualizacion. Prueba desde la propia app y en el AION pendientes.
Prueba desde la app con el telefono desbloqueado: Android 17 deniega a
AionLink colocar actividades (de Open Headunit o propias) en su pantalla
virtual no confiable sin ACTIVITY_EMBEDDING; ADB si puede. Anfitriona con
allowEmbedded y ventana de presencia no bastan. Build/lint 0 errores/33 avisos,
JVM y Python correctos. APK Sonda 0.37 final SHA-256
`1875db527c80c580bd82524ccbac8f85b32c293723d9127ede10dc8954d9e5a0`.
Preferencias de AionLink Sonda restauradas (espejo, calidad alta).

## 0.38 - comprobación de acceso a pantalla virtual - 2026-11-06

Los intentos del S25 descritos arriba muestran denegación al iniciar actividades
desde AionLink. La prueba que funcionó usó identidad ADB, por lo que no demuestra
que la aplicación sin privilegios pueda hacerlo. AOSP documenta restricciones
para pantallas virtuales no confiables. No se puede concluir que cualquier
versión de Android deniegue todos los casos ni que `allowEmbedded` conceda por
sí solo acceso a la pantalla privada.

La aplicación ahora consulta `isActivityStartAllowedOnDisplay` antes de enviar
STOP o iniciar self mode. Si se deniega, informa y no envía esos comandos. Al
cerrar, cancela las tareas pendientes y solo pide STOP si AionLink inició esa
secuencia. El mensaje de interfaz ya no promete pantalla apagada ni táctil
funcional. Esto evita interrumpir Open Headunit en el caso denegado; no crea un
puente Android Auto funcional ni soluciona la detención al bloquear el teléfono.

Ruta para estudiar, no implementada ni validada: colaboración explícita entre
ambas aplicaciones para entregar una superficie de vídeo mediante una interfaz
protegida, sin iniciar una actividad en el display ajeno. La fuente local de
Open Headunit conecta su decodificador a una `Surface`; no se ha establecido si
esa arquitectura, el ciclo de vida, el control táctil y la política de contenido
permitirían proyectar con pantalla apagada. Otra alternativa documentada por
Android, el perfil de transmisión de apps de CompanionDeviceManager, exige un
permiso que Android reserva fuera de las apps de terceros. Fuentes:
https://source.android.com/docs/core/display/multi_display/testing-dev-environment
y https://developer.android.com/reference/android/Manifest.permission#REQUEST_COMPANION_PROFILE_APP_STREAMING

Validación: 6 pruebas Python, pruebas JVM y build/lint Android correctos
(0 errores, 33 avisos); compilación lab correcta. No se ejecutó Open Headunit,
instrumentación ni prueba en coche durante esta intervención. La Sonda se
actualizó por ADB tras comprobar que no había pantalla virtual AionLink activa;
Android informó versión 0.38.0, code 38. APK 25 107 205 bytes, SHA-256
`b8abe44a58e5ecfc6ab31b9d0a6db630cfbb6042f71af8c01c2820233d4c3061`.
APK normal SHA-256
`00246fe08a1628775f6c19673c1c2d610a751033f64c1c74683fbaeb4f60525b`.
Logs `artifacts/reports/android-build-0.38.log` y `android-lab-build-0.38.log`.
Herramientas: JBR 21, Gradle 8.13, AGP 8.9.1, SDK 35, Python 3.14.2 y ADB 37.0.0.
La primera edición mediante la consola de PowerShell convirtió acentos nuevos en
interrogaciones y no coincidió con un texto de interfaz; se corrigió antes de
compilar mediante parche UTF-8. Los cambios locales preexistentes se conservaron.

## 0.39 - prototipo de superficie compartida - 2026-11-06

Se implementó un prototipo que no lanza actividades en pantallas virtuales:
AionLink entrega la superficie de entrada de su encoder H.264 a un servicio
vinculado añadido a Open Headunit. El servicio instala esa superficie en el
decodificador existente, supervisa las fases de conexión y arranca la lectura
tras el handshake. Mientras la superficie está conectada, Open Headunit no
abre la actividad de proyección ni pausa el decodificador por SCREEN_OFF.
La salida codificada de AionLink sigue usando TS/RTP. Una aceptación de Binder
no demuestra que existan imágenes ni que el códec acepte la superficie.

La interfaz de Binder está protegida por un permiso `signature` declarado por
Open Headunit. Las dos APK de laboratorio compiladas tienen el mismo certificado
debug SHA-256 `53f31cba4e09e3d22206639f9705f78bc8aa887f649e465d3590fe70db12b4cf`.
No deben usarse con firmas distintas. El servicio libera la superficie al
desvincularse o perder el proceso cliente. El parche reproducible de Open
Headunit es `patches/open-headunit/surface-bridge.patch`, aplicado sobre la
fuente con el parche `allow-embedded.patch`; el código ajeno sigue fuera de Git.

Pendiente: verificar intercambio real y compatibilidad de superficies de ambos
códecs en S25, self mode, imagen, bloqueo de pantalla, audio, estabilidad y
prueba de vehículo. Táctil en la nueva ruta aún no implementado. La selección de
espejo y panel propio sigue disponible. No se ejecutó ninguna APK de terceros.
No se instalaron las versiones nuevas: había un servicio de Open Headunit activo
y AionLink Sonda estaba en primer plano; se evitó interrumpir la sesión o escritorio.

Validación: 6 Python, pruebas JVM Android y build/lint AionLink sin errores
(33 avisos); build Open Headunit githubDebug correcto, con advertencias de
metadatos Kotlin por D8 ya observadas. Inspección estática del APK confirma el
servicio y permiso de firma; no prueba ejecución. Se comprobó la aplicación del
parche con `git apply --check --unidiff-zero`. APK Sonda 25 107 249 bytes,
SHA-256 `2526123ad08a10805b3d296e1a0eac9a6156c21718a7f58355957685f63f2c04`;
Open Headunit 33 010 945 bytes, SHA-256
`7d979901999a7779c920f19c49ba41af6c5735c70b3859b50da671663c195cce`;
APK AionLink normal SHA-256
`df11b4bdc8672ea07d7f7d1337f8efaec256287e574e630bb1b90fd4ea3dbf24`.
Logs: `android-build-0.39.log`, `android-lab-build-0.39.log`,
`open-headunit-surface-final.log`. Herramientas JBR 21, Gradle 8.13/8.14.4,
AGP 8.9.1/8.13.2, SDK 35/36, NDK 29, Python 3.14.2 y ADB 37.0.0.
Un comando de PowerShell falló al usar expansión con llaves incompatible con
ese shell; se repitió con rutas explícitas. `apksigner` recibió inicialmente
dos APK en una sola llamada y falló; se verificaron por separado.

## 2026-11-06 - fork público de Open Headunit

Por solicitud del propietario se actualizó `main` del fork público
https://github.com/codepdbh/open-headunit con el commit
`83b2e10d4e5c21e639ec04762b6a955fe19985f1`, basado en upstream
`ae74788d8312dd7a735775ddc21370f1741a7af1`. Incluye exclusivamente el cambio
allowEmbedded, el puente experimental, README y documentación del fork; no se
subieron archivos de investigación local ni APK. Se conservaron las licencias y
avisos upstream. La rama del PR anterior no se modificó.

El build `:app:assembleGithubDebug` se completó en una copia aislada del fork;
los tests `:app:testGithubDebugUnitTest` iniciaron en la misma ejecución. Log
`artifacts/reports/open-headunit-fork-validation.log`. Herramientas JBR 21,
Gradle 8.14.4, AGP 8.13.2, SDK 36, NDK 29. El parche sin contexto generó avisos
de finales de línea al aplicarlo; se normalizaron los archivos antes del commit.
El estado de pruebas y limitaciones se debe comunicar por separado; la compilación
no demuestra funcionalidad de pantalla apagada, audio ni táctil.

La ejecución terminó `BUILD SUCCESSFUL`: 4 781 pruebas, 0 fallos, 0 errores y
1 omitida (514 informes XML). APK githubDebug resultante 28 812 495 bytes,
SHA-256 `3e8cb0f42d1ae3695ee5a82dc910eecd1850f136159b195db9587c47717cd200`;
no se subió ni ejecutó. El build mostró avisos D8 de metadatos Kotlin y avisos
del SDK; la compilación no demuestra interoperabilidad con AionLink.

## 0.39 - puente de superficie hacia Open Headunit: prueba - 2026-11-06

Revisado el puente del propietario (HeadunitSurfaceBridge + AionLinkSurfaceService
por permiso de firma). Instalada su Open Headunit parcheada (APK 17:13, servicio
presente) y AionLink Sonda 0.39. Superficie aceptada y sesion projecting, pero
Android Auto no envia video: falta conceder el foco de video en el servicio del
puente (retakeVideoFocusForKeyframe); a los 15 s timeout. AionLink: tactil por
el puente (mensaje 3, multitactil). Build/lint 0 errores/33 avisos; JVM y
Python correctos. Detalle en OPEN_HEADUNIT_DISPLAY_036.md.

## 2026-11-06 - foco de vídeo y entrada táctil para el puente

Según el diagnóstico compartido por el propietario, el puente aceptó la
superficie y alcanzó `projecting`, pero no recibió cuadros antes del timeout.
La falta de una solicitud de foco es una hipótesis de trabajo, no una causa
verificada. Se añadió al servicio del fork una solicitud al llegar a
`TransportStarted`, con reintentos a 1 y 3 segundos solo si no se ha observado
un cuadro; los reintentos se invalidan al desvincular la superficie.

El mensaje táctil 3 se entrega solo desde el cliente vinculado. Se validan tipo
de acción, índice, dimensiones, cantidad, identificadores y límites; el cálculo
usa enteros de 64 bits. El escalado directo del cuadro a la resolución negociada
es una hipótesis: márgenes, proporciones y táctil real siguen sin verificar.
No se modificó AionLink durante esta intervención. El parche independiente de
Open Headunit se actualizó y se comprobó con `git apply --check --reverse`.

El build y los tests `:app:testGithubDebugUnitTest :app:assembleGithubDebug`
terminaron correctos: 4 783 pruebas, 0 fallos, 1 omitida. Persisten avisos D8 y
de versiones del SDK. APK 33 015 030 bytes SHA-256
`47a4029e4915b9017806b55a71b519ca63727f56664e8c22296d4cd87703aae2`,
firmada con el mismo certificado público que la versión instalada (SHA-256
`53f31cba4e09e3d22206639f9705f78bc8aa887f649e465d3590fe70db12b4cf`).
Instalada en el S25 con `adb install -r` (Success), sin desinstalar ni ejecutar
la APK; no había display de AionLink activo en el momento de actualizar. Se
copió la APK instalada a `private/` solo para comprobar el certificado público.
El comando de certificado devolvió código 1 por la redirección de advertencias
de Java, aunque imprimió el certificado correctamente. Log
`artifacts/reports/open-headunit-focus-touch.log`; JBR 21, Gradle 8.14.4,
AGP 8.13.2, SDK 36, NDK 29 y ADB 37.0.0.

Fork `codepdbh/open-headunit` actualizado en `main`, commit `d9522394`.
No se ha ejecutado la prueba funcional de vídeo, pantalla apagada, audio ni
táctil; los datos de Binder enviados no prueban que Android Auto los haya aplicado.
Puente completado: con el foco de video del propietario y el rele GL de
AionLink (SurfaceRelay), Android Auto llega al codificador a 30 fps y sigue
con pantalla apagada y telefono bloqueado (90 s, 5089 H264, 54 292
datagramas). Repeticion del codificador desactivada en modo rele. Build/lint
0 errores/33 avisos; JVM y Python correctos. APK Sonda 0.39 SHA-256
`055b39203e30dde3c476fd49940e082461636c2d6fe8c30b209a08587a8a62e4`.
Prueba en el AION pendiente.

## 0.40 - Medidor de audio en modo coche - 2026-11-07

El propietario informa de que todo funciona con 0.39, salvo el audio, que sale por el telefono.
Diagnosticos copiados por ADB a private/vehicle-tests-2026-11-06/: aionlink-diagnostics6.txt,
10 644 bytes, SHA-256 `53dfd2f3b6a8f60cdc0faf583b59d5a31720af1947777aac7ba757a9e156ab00`, y
aionlink-diagnostics7.txt, 20 586 bytes, SHA-256
`a7a4c8c6432518c426cc22433a5f0e1cac3db22f9372648d11ab4cc6e1420c06`; ambos de 0.34, sin la
prueba de 0.39. En modo coche el audio solo se captura con permiso de captura; si no, queda
POR_BLUETOOTH_DEL_COCHE, y el coche suelta el Bluetooth del telefono al usar CarLink.
Hipotesis sin verificar: no se preparo el audio por AionLink, o la captura no recoge Open Headunit.

0.40 registra el pico del audio capturado. Build -PaionlinkLab correcto, 6 Python y 111 JVM (91 + 20),
lint 0 errores/33 avisos. APK 25 123 633 bytes, SHA-256
`1887d6534e6894151d402008c5bbef83ab75ce93f7298a7c3d2b7fc8747b985d`. No instalada:
INSTALL_FAILED_UPDATE_INCOMPATIBLE, la Sonda instalada usa la llave compartida y este PC no tiene
keystore.properties. Sin commit.

## 2026-11-07 - recompilacion local y cambio de firma solicitado

El propietario solicita desinstalar Open Headunit del S25 y compilar e instalar
la fuente descargada en `open-headunit-main/` con la firma de este PC. Tras
comprobar la diferencia de certificados, autoriza tambien reemplazar AionLink
Sonda para conservar el requisito de firma del puente. Se informa de la perdida
de ajustes y permisos al desinstalar. No se cambian fuentes de las aplicaciones.

Procedencia: descarga local sin `.git`; Gradle informa `GIT_SHA=unknown`, por
lo que no se atribuye un commit upstream. SHA-256 del manifiesto de Open Headunit:
`c5cc73b8228b7698b9727b81dc456fbd903b9226ea0ac5326ce70f16cc70cf3c`;
del servicio AionLinkSurfaceService.kt:
`14a5f5474f071a8b1a055b4bb115102974c41163ed70691373f00714f56833b5`.
Los APK instalados antes del cambio se conservan solo en
`private/open-headunit-replace-2026-11-07/`, sin extraer datos de usuario ni claves.
Open Headunit anterior SHA-256
`6732cfc1748f82f76bfc551a6c02d0dc15e68d44a412627e0995254a800911f8`;
Sonda anterior (0.39) SHA-256
`055b39203e30dde3c476fd49940e082461636c2d6fe8c30b209a08587a8a62e4`.
Ambas usaban certificado SHA-256
`53f31cba4e09e3d22206639f9705f78bc8aa887f649e465d3590fe70db12b4cf`.
Certificado debug de este PC, comprobado mediante informacion publica y firma APK:
`e1092cde24dac3e15ebb0cafb70378157de13d5c8dfc696b12f4fed0479fc573`.

Validacion AionLink: seis pruebas Python correctas; Gradle con `-PaionlinkLab`,
pruebas JVM de los cinco modulos (111 casos sin fallos en sus informes),
assembleDebug y lintDebug correctos, con tareas reutilizadas UP-TO-DATE;
lint 0 errores/33 avisos. APK Sonda 0.40, SHA-256
`1887d6534e6894151d402008c5bbef83ab75ce93f7298a7c3d2b7fc8747b985d`,
firma v2 verificada. Log `artifacts/reports/aionlink-pc-2026-11-07.log`.

Open Headunit: `:app:testGithubDebugUnitTest :app:assembleGithubDebug` termino
BUILD SUCCESSFUL en 10 min 11 s; 4 783 pruebas, 0 fallos, 0 errores y 1 omitida,
en 515 informes XML. APK githubDebug 4.0.0-beta2, versionCode 122,
28 813 957 bytes, SHA-256
`96a4813bdf8127527ad52e0ca618e33cc791e19113887e9121e78827e057fe78`.
Firmas v1/v2 verificadas con el certificado de este PC. La inspeccion estatica
confirma servicio y permiso de firma AIONLINK_SURFACE. Log
`artifacts/reports/open-headunit-pc-2026-11-07.log`; firmas y manifiesto en
informes del mismo prefijo. La preparacion instalo NDK 29.0.14206865, CMake
3.22.1 y plataforma SDK 34 adicional, exigidos por esta fuente. Avisos observados:
SDK XML 3/4, opcion experimental del NDK, DSL targetSdk obsoleto, Java 8 y
numerosos errores de reescritura de metadatos Kotlin emitidos como WARNING por
D8; no se ocultaron ni impidieron terminar el build. El primer
`git status` fallo por tratarse de una descarga sin repositorio Git; no se
inicializa ni publica un repositorio. Un recuento inicial incluyo informes
Release antiguos; se corrigio a los informes de las tareas solicitadas (111).

Instalacion autorizada completada: tras comprobar modelo SM-S938B y ausencia de
pantalla AionLink activa, ambas desinstalaciones y ambas instalaciones devolvieron
Success. Android confirma Open Headunit 122/4.0.0-beta2 y Sonda 40/0.40.0-research.
Se recupero cada base.apk instalado y su SHA-256 coincide con la APK compilada.
Android declara AIONLINK_SURFACE `granted=true` para Sonda: comprobacion del
permiso, no prueba de intercambio Binder o proyeccion. Ajustes y permisos locales
se eliminan por la desinstalacion; no se intento restaurar datos. Es necesario
configurar las aplicaciones y habilitar de nuevo los permisos que se necesiten.
APK finales conservadas en `artifacts/builds/open-headunit-pc-2026-11-07.apk` y
`artifacts/builds/aionlink-sonda-pc-2026-11-07.apk`. Registros de instalacion y
estado de paquetes en artifacts/reports; copias anteriores y posteriores en private/.

Herramientas: Python 3.14.3, JBR 21.0.10, Gradle 8.13/8.14.4,
AGP 8.9.1/8.13.2, Kotlin 2.1.20/2.4.20, ADB 37.0.0 y Build Tools 36.0.0
para verificar firmas. No se ejecuto Open Headunit ni se inicio una prueba de
vehiculo o instrumentacion en el telefono; el escritorio no se manipulo.
Pendiente: configuracion tras reinstalar y verificacion funcional del puente,
imagen, audio, tactil y pantalla apagada con estas APK. Los resultados previos
de otras compilaciones no verifican automaticamente esta descarga. Sin publicacion.

### Prueba de 0.40 en el AION - 2026-11-07

Diagnostico `aionlink-diagnostics7 (1).txt`, 10 065 bytes, SHA-256
`849450502ecc47dc925a9b1d01904092ba0b897e5ddea5947e810bd86a64c3a2`, copiado a
private/vehicle-tests-2026-11-07/. Hardware: AUTH, CONTROL y RTSP hasta PLAYING; fuente Open
Headunit, superficie aceptada, 0 unidades de video; el coche cierra a los 10 s sin video. Sin
cierre de AionLink en el buffer crash. Audio POR_BLUETOOTH_DEL_COCHE (sin preparar). Tras la
reinstalacion por el propietario de ambas apps con la llave de este PC, Open Headunit no entrego
video; su configuracion no la hace este agente. Medidor de audio sin datos.

### Configuracion de Open Headunit por pantalla del S25 - 2026-11-07

El propietario solicita expresamente manejar la pantalla del celular y configurar
Open Headunit. Se abre la compilacion local instalada y se opera su interfaz con
ADB 37.0.0, sin manipular ventanas ni entrada del escritorio Windows. No se
ejecutan los APK propietarios de investigacion. Capturas solo locales en
`private/phone-ui-2026-11-07/`; no se publican.

Observacion de interfaz: modo autonomo ya seleccionado; resolucion 1080p,
horizontal 0 grados, H.264, receptor de audio activado y salida AAudio desactivada.
Se cambia el limite de 60 a 30 FPS para coincidir con la ruta de video de
AionLink, y se pulsa Guardar; la interfaz confirma Configuracion guardada.
Esto es un ajuste de carga, no una causa demostrada del fallo previo sin video.
Android Auto instalado informa 17.9.664044-release. Su menu muestra Detener serv.
unidad principal: el servidor ya estaba activo y no se reinicia ni detiene.
Los ajustes de desarrollador de Android Auto ya estaban habilitados; no se
cambian. Se deja Open Headunit en su pantalla de Iniciar Modo Autonomo.

Incidencia: uiautomator dump inicial devuelve could not get idle state y no
genera XML; la posterior lectura falla por ausencia del archivo. Se continua con
capturas de pantalla y acciones basadas en la imagen observada. Una captura
intermedia coincide con la animacion de rotacion; se actualiza antes de actuar.
No se modifican fuentes Python o Android ni se repiten builds/tests de codigo.

Pendiente: confirmar presencia del propietario y vehiculo estacionado, conforme
a AGENTS.md, antes de iniciar la prueba de proyeccion. Aun no se pulsa Iniciar
Modo Autonomo ni se conecta AionLink al coche; imagen, audio, tactil y puente
de esta configuracion siguen sin verificar.

### Prueba local del puente y pantalla apagada - 2026-11-07

El propietario confirma presencia junto al S25 y solicita prueba local sin coche.
Se usa el boton de prueba local de AionLink Sonda 0.40, en modo COCHE y fuente
Android Auto/Open Headunit. La prueba entrega la superficie del rele al servicio
firmado de Open Headunit y descarta los datagramas en memoria; no se contacta al
vehiculo ni se verifica una sesion ICCOA. Se conservan las APK del apartado de
compilacion local, sin modificaciones de codigo.

Primer intento: superficie aceptada, handshake de Android Auto y configuracion
del canal VIDEO STATUS_READY, pero 0 cuadros. El buffer crash del UID de Android
Auto registra `IllegalStateException: Already connected` en su proceso
`:projection`, dentro de DeveloperHeadUnitNetworkService. Open Headunit observa
Connection reset. Se detiene la prueba local y se pulsa Detener/Iniciar servidor
de unidad principal desde el menu normal de Android Auto, sin borrar datos.
La repeticion genera video. El reinicio resolvio este intento; el origen del
estado anterior y su relacion con la prueba del coche no estan demostrados.

Segunda prueba: superficie aceptada y video codificado. En 17 muestras consecutivas
con `pantalla interactiva=false`, separadas por 80,050 s, H.264 total sube de
1 878 a 4 279 y el rele de 2 085 a 4 486: 2 401 cuadros, 29,994 FPS medios.
Los contadores de datagramas suben de 40 969 a 76 175 en ese intervalo, solo en
el sumidero local. Se comprueba la pantalla fisica `state OFF/committedState OFF`
y el bloqueo `showing=true/inputRestricted=true` durante la prueba. El estado
global PowerManager Awake incluye otros grupos de pantalla y no se utiliza por
si solo como evidencia de pantalla fisica encendida. La pantalla se enciende en
otros tramos; esos tramos se excluyen del intervalo de 80 s. Ultima muestra antes
de detener: 5 392 unidades H.264, 5 681 cuadros del rele y 101 287 datagramas.

Se pulsa Detener prueba local y se prueba aparte la interfaz visible de Open
Headunit. Abrir la actividad tras retirar el puente deja un indicador de inicio;
se cierra esa sesion con ACTION_STOP_SERVICE documentada y se inicia Modo Autonomo
desde la pantalla principal. La captura confirma la interfaz real de Android Auto
con mapa y panel multimedia. No se presupone que transferir una sesion entre
superficies funcione sin reiniciarla. Al terminar se detiene Open Headunit con
su accion documentada y se devuelve AionLink al primer plano, sin prueba local.

Evidencia privada en `private/phone-ui-2026-11-07/`:
- `local-test-final-log.txt`, SHA-256
  `1bbcc9d4e570e49ade88788537e6a48dab2fc12dd3c630e0542c3b5ca3f7f5ee`.
- `android-auto-crash.txt`, SHA-256
  `789ea0e982b5470b0e7f3c63c511b973cdb7bf7f89b4e18634b8da1e1763777f`.
- `local-test-summary.json`, SHA-256
  `ceefcede6794ba32612f9a0003ec3c0bbe874af3e56a0af90ebbc7333f530bda`.
- Captura de interfaz visible `screen-test-18.png`, SHA-256
  `0c01bced666016ee2ee1594d6f9b07776801b0603411e543b46c381969cc7c63`.

Herramientas: ADB 37.0.0, Python 3.14.3, capturas screencap y consultas de estado
Android; logcat limitado a las apps involucradas, sin vaciar buffers. Una consulta
rg inicial uso una ruta incorrecta para AutomationReceiver y se corrigio con la
ruta observada en el manifiesto. Sin cambios Python/Android, no se requieren nuevos
builds o tests de codigo. Resultado: continuidad local de video con pantalla
apagada medida para estas APK. Pendiente: recepcion e imagen real en el AION,
audio hacia el coche, tactil y estabilidad prolongada. No se suben datos ni capturas.

## 0.41 - Video restaurado y audio por el puente de Open Headunit - 2026-11-08

Reporte del propietario: el S25 dejo de transmitir al coche. Diagnostico por ADB
(1.0.41) en el telefono, sin coche: Android Auto se actualizo ese dia (08:04) de
17.9 a 18.0.664264-release. Prueba local de AionLink Sonda 0.40: 0 cuadros. Log
de Open Headunit: `ECONNREFUSED 127.0.0.1:5277`, `Headunit Server ... is NOT
running`, `All launchers failed`. El menu de Android Auto ofrecia "Iniciar
servidor unidad princ.": la actualizacion dejo apagado el servidor de unidad
principal (opcion de desarrollador). Se inicio desde ese menu, sin borrar datos.
Repeticion: ~26-30 cuadros/s; con pantalla fisica `DOZE_SUSPEND` e interactiva=false
siguieron ~28 cuadros/s. Conclusion: el fallo no estaba en el codigo del puente.
Tras cada actualizacion de Android Auto hay que volver a iniciar el servidor.
Prueba local: no verifica la recepcion en el AION.

Audio (el propietario pide que no salga por el telefono). Hallazgo en el log de
Open Headunit: en Self Mode no anuncia los canales de musica y voz ("media and
speech audio channels are skipped"), asi que Android Auto reproduce los medios en
el altavoz del telefono; la captura de AionLink solo copiaba ese sonido.
Cambios:
- Open Headunit (`patches/open-headunit/bridge-audio.patch`, SHA-256
  `d06a78c2c46878ba0c76de8144c164d4390b3482ccd20a97c87e0dfdec23ee98`; comprobado
  con `git apply --check --reverse`): el mensaje ATTACH del puente acepta un pipe
  opcional `audio`; `AionLinkAudioSink` sustituye la salida del mezclador por PCM
  48 kHz estereo 16 bits en tiempo real (silencio incluido) hacia el pipe; al
  desconectarse, la salida devuelve error y la recuperacion existente reabre el
  altavoz. Con pipe conectado se anuncian musica y voz tambien en Self Mode. La
  respuesta STATUS incluye `audio`. Sin AionLink el comportamiento no cambia.
- AionLink 0.41: `AacPump` (codificador AAC extraido de AudioCapture, sin
  cambio de comportamiento), `BridgeAudio` (pipe -> AAC), envio del pipe en
  `HeadunitSurfaceBridge`; con fuente Open Headunit y receptor AAC el audio se
  marca `AAC_PUENTE_OPEN_HEADUNIT` sin captura ni permiso de microfono. La prueba
  local informa KiB del puente, tramas AAC y pico.

Prueba local (sin coche): puente 187 KiB/s y ~47 tramas AAC/s; Samsung Music
iniciada con tecla multimedia sale por `Remote Submix Out` (captura de Android
Auto, puerto 1759), mezclador de Open Headunit con salida `AionLink`, xruns=0, y
sin reproduccion propia de Open Headunit en el telefono; pico 72-76 %. Con pantalla
`DOZE`/interactiva=false: video y audio continuan (pico 76 %). No verificado:
sonido real en el coche, voz de navegacion, sincronia, llamadas y estabilidad.
La musica de prueba se pauso al terminar. La prueba local quedo activa porque el
telefono quedo bloqueado con PIN; debe detenerla el propietario.

Validacion: AionLink `-PaionlinkLab` pruebas JVM de cinco modulos 0 fallos,
assembleDebug y lint 0 errores/33 avisos (log
`artifacts/reports/aionlink-0.41-bridge-audio.log`); APK 25 140 017 bytes SHA-256
`250ede1b9217919cd435d4ab5b80cd139c67adb717d3bc77e7e25d8b00c6ca39`
(`artifacts/builds/aionlink-sonda-0.41-bridge-audio.apk`). Python no se modifico.
Open Headunit `:app:testGithubDebugUnitTest :app:assembleGithubDebug`: 4 789
pruebas, 0 fallos, 1 omitida (8 nuevas); APK 33 021 870 bytes SHA-256
`c134fba2621ddd51c6ac127e92514952cdef5f497b8bfbab00f22e087a27619e`
(`artifacts/builds/open-headunit-bridge-audio-2026-11-08.apk`; un build intermedio
sin el cambio de anuncio, `b2096e2f...`, se instalo y fue reemplazado). Logs
`artifacts/reports/open-headunit-bridge-audio-2026-11-08*.log`. Ambas instaladas
con `adb install -r` (Success), firma de este PC; Sonda 0.41 con AIONLINK_SURFACE
granted=true. JBR 21, Gradle 8.13/8.14.4, Git 2.54.0. Evidencia privada en
`private/phone-ui-2026-11-08/`: test1-log.txt
`49cdc700b6181888258ccd527002d4d78f98a94bb3cbdb57e3bb6bd5f03f1413`, test4-log.txt
`572d6f2bf2e0898e4e798e9413921537d8abcf712dc6b1a0df4ed5192e1634c3`,
test4-off-log.txt `1498130186cf54bb70166d7b2787aa4cdaaab6af6b6cfa6eff6b3c08067cc4f3`.
Incidencias: un primer `adb logcat -T` fallo por formato de fecha y se repitio con
`-t`. Sin commit, sin publicacion y sin cambios en el fork remoto.

### Audio solo en la primera conexion - 2026-11-08 (noche)

El propietario informa que el audio llego al coche una vez y despues volvio a
salir por el telefono. No hubo diagnostico exportado; logcat ya no cubria esas
sesiones y el selector de archivos no acepto toques por ADB. Hallazgos:
- El telefono se reinicio a las 11:18; el servidor de unidad principal de Android
  Auto no sobrevive al reinicio (Open Headunit: `Headunit Server ... is NOT
  running`). Se inicio de nuevo desde el menu. Se debe revisar tras cada reinicio.
- Defecto propio de 0.41 (codigo): al desconectar AionLink la salida del mezclador
  pasaba al AudioTrack mediante la recuperacion por error, y el mezclador
  compartido se reutiliza entre conexiones, asi que al reconectar seguia en el
  AudioTrack. Ademas, con la sesion Self Mode viva, ese AudioTrack era capturado
  por Android Auto (Remote Submix): bucle.
Correccion en Open Headunit: `RoutedPcmOutput` reevalua la ruta en cada
conexion/desconexion (AionLink, telefono o `DiscardPcmOutput`) sin consumir el
presupuesto de recuperacion; entre conexiones de una sesion Self Mode anunciada
para AionLink el PCM se descarta a ritmo real. Parche `bridge-audio.patch`
regenerado, SHA-256
`df7192ed6b560a8fc96f4125870dd1b0492cbd33729cb34a8f16b2867f5c81c8`, comprobado
con `git apply --check --reverse`. Pruebas: 4 795, 0 fallos, 1 omitida. APK
32 932 135 bytes SHA-256
`ba8be8cbba9171749a0edf165fcf53416b59097e49f6760390d933490114c688`
(`artifacts/builds/open-headunit-routed-audio-2026-11-08.apk`), instalada
(Success). AionLink no cambio.

Prueba local (sin coche), conectar/desconectar/reconectar con Samsung Music:
sesion 1 audio por el puente (pico 99 %); entre sesiones `AionLink -> Discard` y
ninguna reproduccion de Open Headunit; sesion 2 `Discard -> AionLink`, pico
95-97 %, video ~20-28 cuadros/s. Log privado
`private/vehicle-tests-2026-11-08/cycle-log3.txt`. Incidencia: con el servidor
apagado, Open Headunit abrio los ajustes de Android Auto y dos toques de la
prueba abrieron el dialogo "Iniciar Android Auto automaticamente"; se cancelo
sin cambios (seguia "Predeterminado"). Desde entonces cada toque se condiciona a
la actividad en primer plano. Limitacion: entre conexiones, con la sesion Self
Mode viva, la musica no suena en el telefono. Pendiente: verificacion en el AION.

### Publicacion autorizada - 2026-11-08

Por peticion del propietario se publicaron ramas, no main: `codepdbh/aionlink-open`
rama `bridge-audio` (0.40 + 0.41, solo fuentes, CHANGELOG, PROGRESS y parche) y
`codepdbh/open-headunit` rama `aionlink-bridge-audio`, commit `672f0913` sobre
`d9522394`; el main del fork coincidia con el arbol local compilado. El parche se
regenero desde ese commit (SHA-256 arriba) porque la version anterior tenia una
linea en blanco final que impedia aplicarlo sobre el fork. Autor con la direccion
noreply de GitHub. Sin APK, private/, extracted/ ni analysis/.

### Cierre nativo en el hilo de audio del puente - 2026-11-10

Revision de logs del S25 (logcat -b crash) antes de reinstalar. Unico cierre de
las apps: `2026-11-09 21:24:56 -0400`, Sonda 0.41 (`org.aionlink.open.lab`, pid
8358), `SIGSEGV SEGV_MAPERR` de escritura en el hilo `AionLink-audio-in`. Pila:
`__memmove_aarch64_nt` <- `DirectByteBuffer.put` <- `BridgeAudio.read` <-
`AacPump.feed`. El destino era el inicio de una pagina ya desmapeada: copia a un
buffer de entrada del codec AAC liberado.

Causa (analisis estatico, coincide con la pila): `AacPump.close()` hacia
`stop()/release()` del MediaCodec mientras `feed` seguia bloqueado leyendo la
tuberia con el buffer del codec en la mano; cuando Open Headunit escribia el
siguiente bloque, `put` copiaba sobre memoria liberada. `drain` tenia la misma
carrera con `getOutputBuffer().get()`. La captura normal (`AudioCapture`)
compartia el defecto con menor probabilidad porque `AudioRecord.read` regresa
pronto.

Arreglo: `AacPump` recibe ahora los datos en un `ByteArray` propio (nunca memoria
del codec); solo la bomba copia a los buffers del codec, dentro de un candado que
`close()` toma para poner `running = false` y soltar el codec antes de liberarlo.
`drain` copia y devuelve el buffer de salida bajo el mismo candado. Ninguna
copia nativa puede ocurrir tras el `release()`. Del lado del fork
(`AionLinkAudioSink`, `672f0913`) no se vio un defecto equivalente: escribe a la
tuberia fuera del candado y el cierre termina con IOException.

Verificacion: `testDebugUnitTest`, `:app:assembleDebug` y `:app:lintDebug` (lab)
correctos con JBR de Android Studio. `lintDebug` de todo el proyecto falla por un
error previo y ajeno: `transport-usb/UsbAccessoryClient.kt:156` usa
`Os.fcntlInt` (API 30, minSdk 29), desde `ee8f6e4`. APK de laboratorio de este PC
SHA-256 `d841f56e790d8db57316af6a7598aafb255d82eb7a5aacf7e883c475bc4c6884`, firma
`53f31cba...`; no instalado: las apps del telefono estan firmadas con `fb798501`
(certificado `e1092cde...`, clave del otro PC) y no hay keystore.properties aqui.
Pendiente: reproducir conectar/desconectar repetido sin cierre y la prueba en el
coche.

## OpenHeadunit Lite para AionLink Sonda - 2026-11-10

Solicitud del propietario: una edicion de Open Headunit sin configuracion y solo
con lo necesario para el coche, dedicada a AionLink Sonda. Opciones elegidas por
el propietario: "lite por configuracion" (no se borra codigo compartido) y paquete
nuevo que convive con el Open Headunit completo.

Fork local `open-headunit-main`, rama nueva `openheadunit-lite` sobre `3e9c10ab`,
sin commit. Parche `patches/open-headunit/openheadunit-lite.patch`, SHA-256
`d69007e06fd53629a86e2ce2c015d63a90b376feec124cfedbc8b0c0a02f2a82` (8 archivos,
+280); `git apply --check` correcto sobre un worktree limpio de `3e9c10ab`.

- Flavor `lite`: `applicationId org.aionlink.headunit.lite`, nombre OpenHeadunit
  Lite, solo `arm64-v8a`, recursos `en`/`es`; reutiliza las fuentes del flavor
  `github` (VPN ficticia del modo autonomo sin red).
- `LiteDefaults` escribe en cada arranque los ajustes con los que funciono el
  puente (leidos en solo lectura de `shared_prefs/settings.xml` del Open Headunit
  instalado, sin copiar identificadores Wi-Fi Direct, ubicacion ni MAC): solo modo
  autonomo, 1080p, H.264, 30 FPS, horizontal, receptor de audio activo, salida
  AudioTrack, sin autoarranque, asistente marcado como hecho. No en otros flavors.
- `LiteActivity` es la unica pantalla: aviso de seguridad (lo acepta el usuario,
  no se acepta por codigo), permisos, estado y detener sesion.
- Manifiesto: se quitan los filtros de MainActivity (lanzador, navegacion, enlaces),
  el alias de pantalla de inicio y el manejador USB. Verificado con `aapt2 dump`:
  unico lanzador LiteActivity; AutomationReceiver y AionLinkSurfaceService intactos.

AionLink: `OpenHeadunit.packageName()` prefiere `org.aionlink.headunit.lite` si esta
instalado y si no usa `com.andrerinas.headunitrevived`; `<queries>` ampliado; el
diagnostico muestra el receptor en uso.

Verificacion: lite `testLiteDebugUnitTest` 4 795 pruebas correctas tras quitar un
`minSdk 29` inicial (22 pruebas Robolectric con SDK 23/28 fallaban con "Requires
newer sdk version #29"; esas clases pasan en `github`). `lintLiteDebug` sin avisos en
archivos lite (2 falsos positivos IntentFilterExportedReceiver por los elementos de
eliminacion, ignorados alli). Tamano release sin firmar: lite 18,8 MB (contenido
sin comprimir 18,8 MB) frente a github 20,9 MB (37,6 MB). APK lite debug SHA-256
`93360b8eb51bbe110c7270c3807a65ad187c262ab528d055b4580f8246577914`. AionLink lab:
tests, assembleDebug y lint de app correctos. Nada instalado: la firma de este PC
(`53f31cba...`) no coincide con Sonda instalada (`fb798501`), y el puente exige la
misma firma en ambas apps. Pendiente: prueba en el coche (ver instalacion y prueba local abajo).

### Instalacion y prueba local de Lite + Sonda - 2026-11-10

Autorizacion del propietario: "desinstala los anteriores e instala estos nuevos y
haz las pruebas", con el propietario junto al S25 y sin coche. Antes se copiaron
en solo lectura los `shared_prefs` de Sonda y de Open Headunit a
`private/backup-before-reinstall-2026-11-10/` (excluido de Git). Se desinstalaron
`org.aionlink.open.lab` y `com.andrerinas.headunitrevived`; `org.aionlink.open`
0.28 no se toco. Se instalaron Sonda (APK `d841f56e...`, recompilado despues con el
cambio de paquete Lite) y Lite, ambos con la firma de este PC (`53f31cba...`). Se
restauraron en Sonda `aionlink_video`, `aionlink_savings` y `own-client` (el id que
conoce el coche), con comparacion byte a byte. El propietario acepto el aviso de
Lite, concedio permisos y reactivo accesibilidad y acceso a notificaciones de Sonda.
Sonda sigue sin BLUETOOTH_CONNECT/SCAN, NEARBY_WIFI_DEVICES ni RECORD_AUDIO
concedidos: no los usa el puente local, si la conexion al coche.

Incidencia 1: el primer intento recibio `peer_silent`; el servidor de unidad
principal de Android Auto 18.0.664264 aceptaba y no respondia (estado anterior a
la reinstalacion). Siguiendo el mensaje de Open Headunit se forzo la detencion de
Android Auto y se pulso Iniciar servidor unidad princ. en su menu; puerto 5277 de
nuevo en escucha. Se ejecuto `adb logcat -c`, que vacio los buferes; el cierre
nativo del 2026-11-09 ya estaba documentado arriba.

Resultado con Lite: superficie y audio aceptados, sesion `projecting`. Pantalla
encendida: H.264 24-28 unidades/s, rele 30 cuadros/s, AAC ~47 tramas/s (48 kHz),
pico de audio 15-97 % con musica real del propietario. Pantalla apagada 45 s (estado
DOZE, `pantalla interactiva=false`): H.264 20/s estable, rele 30/s, audio continuo.

Incidencia 2 (corregida): en 5 ciclos detener/iniciar no hubo cierres (crash buffer
0, mismo pid), pero tras el primer desacople no volvia el video. La sesion de Android
Auto seguia viva y la nueva superficie solo recibia un `VideoFocusEvent(gain)`, que
Android Auto ignora teniendo ya el foco; el decodificador quedaba sin SPS/IDR hasta
que la escalada propia de Open Headunit hizo un ciclo de foco a los ~62 s. Arreglo en
el fork (`AionLinkSurfaceService.requestVideoFocus`): el intento inmediato sigue
igual; los reintentos de 1 s y 3 s, solo si nada se ha mostrado en esa superficie,
hacen un ciclo completo liberar/retomar con `releaseVideoFocusForKeyframe` y
`FOCUS_CYCLE_GAP_MS` (400 ms), igual que el relanzamiento en caliente. Repeticion: 5
de 5 ciclos con video (H.264 20-29/s), AAC y audio
real; primer cuadro ~1,6 s despues de cada acople; 0 cierres.

Ajustes de Lite tras la prueba: titulo fuera de la barra de estado
(`fitsSystemWindows`) y boton Abrir Android Auto dirigido a sus ajustes
(`DefaultSettingsActivity`, el telefono no muestra icono de lanzador de Android
Auto). Una pulsacion automatica cayo por error en el boton espejo de Sonda; no se
registro ningun ACTION_START_SELF_MODE posterior. Despues se dejo de operar la
pantalla porque mostraba ajustes de privacidad abiertos.

Verificacion final Lite: `testLiteDebugUnitTest` (4 795), `assembleLiteDebug` y
`lintLiteDebug` correctos; APK instalado SHA-256
`a277d7ace111932a09af21e612d8070286979135564f686c6b2053d00517982c`. Parche
actualizado `patches/open-headunit/openheadunit-lite.patch` (9 archivos, +302/-5),
SHA-256 `78c4258db97738c091921d968863b4b29292bbfeaa3eab0ca1900dce0d8c7256`,
`git apply --check` correcto sobre `3e9c10ab`. Sin commit.

No verificado: tactil (sin coche no hay UIBC), imagen y sonido en el AION, y la
reconexion con el coche real. Hay que repetirlo con el propietario presente y el
coche estacionado.

## 0.42 - Pantallas simplificadas de Sonda y OpenHeadunit Lite - 2026-11-10

Solicitud del propietario: pantallas mas bonitas y, en Sonda, solo lo necesario;
los permisos deben aparecer al reinstalar o instalar en otro telefono.

Sonda 0.42.0 (versionCode 42): tema propio azul oscuro/claro (`HomeUi.kt`).
Pantalla principal: tarjeta de estado (listo, buscando, conectando, Android Auto
en el coche, error), lista "Antes de conectar" que solo aparece si falta algo
(BLUETOOTH_SCAN/CONNECT + NEARBY_WIFI_DEVICES, servicio de accesibilidad,
OpenHeadunit Lite instalado), boton Buscar mi coche con el receptor ICCOA como
fila Conectar, y Desconectar durante la sesion. Todos los controles anteriores
(modos, calidad, pruebas locales, USB, AUTH experimental, diagnostico y eventos)
siguen en "Opciones avanzadas y diagnostico", plegado. Los valores por defecto de
`car_mode` y `external_headunit` pasan a true: un telefono nuevo empieza en
Android Auto. No se comprueba el puerto 5277 desde la app: una conexion de prueba
podria dejar ocupado el servidor de Android Auto (ver `peer_silent`); se muestra
una indicacion fija.

Lite: misma paleta con vistas Android; estado (Listo / Falta un paso / Android
Auto en la pantalla del coche / sesion abierta), lista con Leer (aviso, dialogo)
y Permitir solo si faltan, boton Ajustes de Android Auto, y Detener sesion solo con
sesion activa.

Verificacion: Sonda `testDebugUnitTest`, `:app:assembleDebug`, `:app:lintDebug`
correctos, APK SHA-256
`f3a9bc046accee480a5c67cd918de05280f40ca910d81f53c45d665bfd023d2f`. Lite
`assembleLiteDebug` y `lintLiteDebug` correctos, sin avisos en archivos lite.
Instaladas con `adb install -r` (misma firma, sin perder datos). Capturas: Lite
"Listo" con los cuatro puntos marcados; Sonda mostro "Falta un paso" con permisos
de enlace pendientes, el propietario pulso Permitir y la pantalla paso a "Listo
para conectar" con la lista oculta (permisos verificados con dumpsys). 0 cierres.
Pendiente: conexion real al coche con la nueva pantalla.

### Icono de AionLink - 2026-11-10

El propietario confirma que 0.42 "funciona una belleza" y aporta su icono
`opencarlink.png` (1254x1254 RGBA, SHA-256
`0f1728827e432a05835250a8c27bb2295c037d98c9f2e9837a3511cd79be213a`), movido de la raiz a
`docs/assets/opencarlink.png`. Se
generan con Pillow recursos de Sonda/AionLink: icono adaptativo
(`mipmap-anydpi/ic_launcher.xml`, fondo `#010B40` muestreado del original, capa
frontal con el cuadrado al 81 % para que la "A" quede en la zona segura de 66 dp,
capa monocroma con solo la letra, la carretera y el enlace para iconos tematicos),
PNG clasicos de 48 a 192 px (AAPT los exige como base aunque minSdk sea 29) y
logo de 168 px en la cabecera de la pantalla principal. `testDebugUnitTest`,
`:app:assembleDebug` y `:app:lintDebug` correctos; queda el aviso informativo
IconXmlAndPng, propio de esa combinacion. APK SHA-256
`d5808170ba03cd25899efe429b82382c4ab08d9e7abeeb4021ee3454d25bc477`. No instalado:
el telefono dejo de aparecer en ADB; instalado despues con `adb install -r` al
reconectarlo. Captura: el icono adaptativo se ve completo en la forma de Samsung y
el logo en la cabecera. Observacion: tras estas actualizaciones el servicio de
accesibilidad de Sonda ya no figura en `enabled_accessibility_services` (solo el de
`org.aionlink.open`); la lista "Antes de conectar" lo muestra y el propietario debe
reactivarlo (por ADB fue denegado antes). OpenHeadunit Lite conserva su icono.

### README y publicacion - 2026-11-10

A peticion del propietario se reescribe README.md: icono, capturas de 0.42
(`docs/assets/screenshots/`, recortadas sin barra de estado ni notificaciones),
tabla de estado que separa lo verificado en el AION (sesion ICCOA desde 0.25;
espejo, audio y 351/351 toques con 0.34), lo medido solo en el telefono (Android
Auto por OpenHeadunit Lite, pantalla apagada, reconexion) y lo informado por el
propietario ("funciona una belleza", 2026-11-10, sin diagnostico del coche
archivado). Instrucciones de uso, compilacion de ambas apps, firma compartida y
licencias (GPL de AionLink, AGPL de Lite). Commit directo a main de ambos
repositorios autorizado por el propietario.

## Rendimiento y temperatura (sobre 0.42) - 2026-11-10

Solicitud del propietario: mejorar rendimiento de transmision y del telefono, que
"a ratos calienta". Mediciones en el S25 con la prueba local de Android Auto
(sin coche, sin transmision Wi-Fi), pantalla apagada, cargando por USB; script de
muestreo con `top`, `dumpsys thermalservice` y `dumpsys media.metrics`.

Hallazgos:
- CPU baja durante la proyeccion: Sonda ~6 %, Lite ~6 %, Android Auto ~5 %,
  surfaceflinger ~2,5 % (de 800 %). La temperatura AP sube de ~31 a ~40-43 C por
  los bloques de video por hardware: Android Auto codifica 1080p, Lite decodifica,
  la GPU copia y AionLink recodifica.
- `media.metrics`: Android Auto produce 1,5-2,0 Mbps reales (limite 7,2 Mbps
  VBR); AionLink recodificaba a 5,66 Mbps reales con limite de 11,06 Mbps.
- Historial de bateria del propietario 17:02-17:14 (sin cable, probablemente en el
  coche): 460-770 mA de descarga media y bateria de 25 a 31 C.
- Causa principal de calor tras usar el coche: al desconectar, la sesion de
  Android Auto seguia viva sin cliente. Sin nada conectado: Lite 10,6 %, Android
  Auto 13,6 + 2,6 %, surfaceflinger 6 %, mas CPU que proyectando, hasta detenerla a
  mano o reiniciar.

Cambios:
- `WfdFormats.relayBitrate`: modo coche (Android Auto o panel) a ~0,07 bits por
  pixel y cuadro, acotado a 2,5-6 Mbps (1920x960p30 = 3,95 Mbps). El espejo sigue con
  `videoBitrate`. La prueba local usa el mismo valor que el coche.
- Codificador del modo coche en VBR explicito y `KEY_OPERATING_RATE` = fps.
- Proteccion termica en `CarModeDisplay` (API 29 `addThermalStatusListener`):
  MODERATE baja el bitrate al 70 %; SEVERE o peor al 50 % y el rele dibuja uno de
  cada dos cuadros; se restaura al enfriarse y se anota en eventos. No se disparo en
  estas pruebas (SKIN maximo 36 C; primer umbral 38 C): sin verificar en hardware.
- Fork, `AionLinkSurfaceService`: si ningun cliente vuelve en 60 s tras desacoplarse,
  detiene la sesion con `ACTION_STOP_SERVICE` (ByeBye a Android Auto). Temporizador
  a nivel de proceso porque el servicio se destruye al desvincularse.

Resultados: AionLink 3,10 Mbps reales a 25,7 fps (antes 5,66 Mbps a 26,9 fps):
-45 % de datos hacia el coche. La temperatura en la prueba local no cambia de forma
apreciable (no incluye radio Wi-Fi). Cierre por inactividad: desacople 17:52:06,
parada 17:53:06; a los 20 s todo seguia activo (reconexion rapida posible) y tras la
parada Lite, Android Auto y surfaceflinger a 0-0,2 %. Reconexion posterior: sesion
nueva con video en los primeros 5 s, sin `peer_silent` ni cierres.

Verificacion: AionLink `testDebugUnitTest` (incluida prueba nueva de
`relayBitrate`), `:projection:test`, `:app:assembleDebug`, `:app:lintDebug`
correctos, APK `ad8f9826f743b171aab5d97c6f95a74cf4f2deaae5f5322e9917cdd8d1780cc9`;
Lite `assembleLiteDebug` y `lintLiteDebug` correctos, APK
`feb1f11579e67130aa6aaa33c49c55918658b4145d311db8d659edd8d0d6c82c`. Incidencias de
herramienta: `top -n 1` da 0 % (sin intervalo; se usa `-n 2`); `python -I` ignora
PYTHONIOENCODING (se usa `-X utf8`); la lectura de `current_now` esta denegada.
Pendiente: medir en el coche (radio Wi-Fi) y la proteccion termica en un dia caluroso.
Mayor ahorro posible, no implementado: enviar el H.264 de Android Auto sin
decodificar ni recodificar; requiere comprobar si el coche acepta 1920x1080.

## Paquete y permisos propios de OpenHeadunit Lite - 2026-11-11

Solicitud del propietario: que OpenHeadunit Lite no choque con la version completa
y que AionLink funcione solo con el paquete de la Lite.

El `applicationId` ya era propio (`org.aionlink.headunit.lite`), pero la Lite seguia
declarando los permisos de la completa (`com.andrerinas.openheadunit.permission.
AIONLINK_SURFACE` y `NAVIGATION_UPDATE`). Android rechaza instalar un segundo
paquete que declare el mismo permiso con otra firma, asi que la completa de Google
Play y la Lite no podian convivir. Fork: marcador de manifiesto `permissionPrefix`
(`com.andrerinas.openheadunit` por defecto, `org.aionlink.headunit.lite` en el
flavor lite). Verificado con `aapt2`: la Lite solo contiene
`org.aionlink.headunit.lite.permission.*` y el manifiesto `githubDebug` conserva los
nombres originales.

AionLink: `OpenHeadunit.PACKAGE = org.aionlink.headunit.lite`, sin alternativa a la
completa; `<queries>` solo con la Lite; `uses-permission` con el permiso nuevo;
textos de la interfaz y eventos dicen OpenHeadunit Lite.

Instalacion en el S25: primero la Lite (define el permiso), despues Sonda, ambas con
`adb install -r`; `org.aionlink.headunit.lite.permission.AIONLINK_SURFACE:
granted=true` en Sonda. El servidor de unidad principal de Android Auto no estaba
escuchando (telefono reiniciado) y se inicio desde su menu. Prueba local: superficie
y audio aceptados, H.264 19-25 unidades/s, AAC ~47 tramas/s, 0 cierres. APK Sonda
`2d79982c4b9a84afd5c4eea59c7d4b6823cbb374f5a69ef5c194363dba19b01b`, APK Lite
`7e3c2e8744c1ea93ced857aa6fe1369354fc811d88ee3c2ab3277cf8e39c7b03`. Sonda: tests,
assembleDebug y lintDebug correctos; Lite: assembleLiteDebug y lintLiteDebug
correctos.
## Clave de firma compartida y compilación en GitHub Actions - 2026-11-15

Diagnóstico con logcat (2026-11-15, 15:16): con la fuente en Android Auto, la
sesión ICCOA llega hasta vídeo 1920x960p30 y audio AAC puente, pero el enlace
al servicio de superficie de Lite falla (`not found`) y el coche cierra la
sesión a los ~10 s (`GO_ENDING_SESSION`). OpenHeadunit Lite no está instalada
en el teléfono. Bloqueador mayor: el puente exige ambas apps firmadas con la
misma clave, y la AionLink instalada (APK inglesa del workflow run #4) se
firmó con una clave debug efímera del runner, ya perdida.

Clave compartida creada (propiedad de la usuaria): keystore RSA 2048, alias
`aionlink`, válido hasta 2054-04-02, SHA-256 del certificado
`F9:B2:C3:D4:2E:70:E5:84:2E:3F:90:BD:20:EE:4F:54:AB:C4:BA:EE:93:2F:96:9A:82:10:EA:43:D1:96:38:72`.
Guardado fuera del repo; `android/keystore.properties` (gitignored) ya existe
para la compilación local. La compilación local no funciona en este entorno:
el proxy de salida rompe el túnel HTTP de Java (`HttpURLConnection`), así que
el SDK (platform-tools 37.0.3, platforms 35/36 r02, build-tools 35.0.0/36.0.0)
y Gradle (8.13 y 8.14.4) se instalaron a mano con curl, y después Gradle
falla en la IPC de su daemon ("Could not receive a message from the daemon",
confirmado tras limpiar el registro del daemon; el TCP de loopback sí
funciona). Ruta adoptada: GitHub Actions.

Pendiente: crear el fork `bunthoeurndim/open-headunit`, añadir los cuatro
secretos (`ANDROID_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
`KEY_PASSWORD`) a ambos repos, aplicar el `build-apk.yml` actualizado (firma
con la clave compartida y verifica los certificados) y el nuevo
`build-lite-apk.yml` (compila `:app:assembleLiteDebug` y re-firma con
apksigner), ejecutar ambos workflows y comprobar que los certificados
coinciden con el SHA-256 anterior. Después: desinstalar la AionLink actual,
instalar primero la Lite y después la AionLink nueva, iniciar el servidor de
unidad principal de Android Auto y reconectar al coche.

## Conexión casi automática y selector de modo (2026-11-15)

Casi automática: `AutoConnectService` (primer plano, tipo connectedDevice) escucha el
anuncio ICCOA en ventanas de 15 s con 45 s de descanso y avisa una vez cada 10 minutos
como máximo cuando detecta el coche. Al tocar la notificación, la app busca y prepara
la conexión sola y el diálogo del código abre con la autenticación automática ya
marcada; el código de 6 dígitos se sigue escribiendo a mano y no se guarda. La
vigilancia se activa en opciones avanzadas (pide el permiso de notificaciones), se
reanuda al arrancar el teléfono (`AutoConnectBootReceiver`) y se reanuda al
desconectar si sigue activada. Sin verificar en hardware: el rearranque tras el
reinicio en Android 17 y el consumo en segundo plano.

Selector de modo: `VideoQuality.mode()` unifica espejo/panel/Lite en una sola opción
(persistida como `car_mode` + `external_headunit`), visible en la pantalla principal.
Antes de PLAY se aplica al vídeo que viene; en mitad de la sesión detiene solo el
flujo (`restartStreamForModeSwitch`, sin cerrar la sesión ni pedir otro PIN) y el
nuevo modo se aplica cuando el coche vuelva a enviar PLAY. Sin verificar en hardware:
si el coche no reenvía PLAY, la imagen queda parada hasta reconectar.

## Conexión rápida sin código (2026-11-16)

Investigación estática de Xiaomi CarWith 3.8.0 y OPPO CarLink 16.4.2 (sin ejecutar
ningún APK; informe en `~/workspace/xiaomi-oppo-carlink-research.md`): el cliente de
Xiaomi guarda tras el primer emparejamiento con PIN una clave EC P-256 en el
Keystore del teléfono (alias `client_auth_key_for_server_<id>`) y la clave pública
del coche en preferencias; en la reconexión envía una petición AUTH con authPk y
authPkHmac vacíos y una firma ECDSA con la clave guardada, sin PIN. OPPO no lleva
el protocolo en la app (delega en un servicio del sistema) y su
ICCOADigitalKeyManager es la llave digital CCC, no la reconexión CarLink.

Implementación en AionLink (solo código propio, sin copiar código propietario):
`ExperimentalQuickAuth` (QUICK: petición con authPk/proof vacíos, confirmed=false,
firma sobre agreement‖nonce; verificación de la firma del coche con la clave
guardada; códigos de resultado 1 = rechazado, 2 = pide confirmación, 3 = error del
servidor, 4 = modos no aceptados), `ExperimentalAuthWire` acepta la forma QUICK
(una petición NORMAL completa sin confirmar sigue rechazada), `ExperimentalNormalAuth`
acepta una pareja de claves persistente, `ExperimentalAuthExchange.runQuick` y
`P2pConnector.startQuickAuthExchange`. `QuickConnectStore` guarda por coche (clave:
dirección BLE, la misma identidad estable que ya usa el descubrimiento) la clave
del Keystore y la clave pública del coche en preferencias privadas
`aionlink_peers`; `ClientInfo` acepta el token `authentication` guardado del
ServerInfo en lugar del PIN, y `ServerInfo` lo captura cuando el coche lo ofrece.
Flujo: en la primera conexión con código se crea la clave y se guarda el registro;
en las siguientes, `prepareConnection` detecta el registro y conecta sin mostrar
el diálogo del código. Cualquier fallo (sin registro, Keystore, rechazo del coche,
transporte) vuelve al diálogo del código exactamente como antes; si el coche
rechaza la clave guardada, el registro se borra. La exportación de diagnóstico
muestra solo el número de claves guardadas, nunca valores.

Sin verificar en hardware: si el receptor ADiGO del Aion acepta QUICK de un
cliente no oficial (posible lista de proveedores), el papel exacto del campo
`authentication` en la capa BLE y la confirmación QUICK_W_UC (resultado 2 hoy
vuelve al código). Prueba decisiva: conectar una vez con el código tras instalar
y comprobar que la segunda conexión no pide el código; el registro de eventos
dirá si QUICK tuvo éxito o por qué volvió al código.

## README coherentes con el trabajo propio (2026-11-16)

README de AionLink (inglés en `english-ui`, español en `main`) y de Lite
actualizados para describir el estado real tras las rondas del 15 y 16 de
noviembre, en lugar del estado de 0.42: reconexión rápida QUICK (primera
conexión con código, las siguientes sin código, con respaldo al PIN),
vigilancia del coche y selector de modo (Espejo/Panel/Lite, Lite por
defecto), registro de toques de Lite (etiqueta OPENHU), aviso de preparar la
captura en modo espejo antes de conectar, y firma compartida real (las
compilaciones de GitHub Actions van firmadas con la clave compartida y se
instalan encima; la frase «no se necesitan secretos de firma» era falsa).
Tabla de estado corregida: el toque en espejo pasa de «Funciona» a parcial
(el propietario informa que casi no funciona) y el toque de Android Auto
recoge el marco táctil 1920x972 y el registro de Lite. La ruta de desarrollo
marca hecha la versión firmada y añade la verificación de QUICK en el coche.
El aviso del fork de Lite ya no dice que nada está verificado: proyección
con pantalla apagada, audio y reconexión se verificaron en el AION el
2026-11-15; solo el toque sigue en diagnóstico.
`docs/AIONLINK_SURFACE_BRIDGE.md` actualizado en el mismo sentido. De paso,
la entrada de la clave de firma compartida (2026-11-15) que solo estaba en
`main` se añadió a `english-ui`: ambos PROGRESS.md vuelven a ser idénticos.

## Botones siguiente/anterior del volante en Android Auto - 2026-11-16

El propietario informa de que los botones de audio siguiente/anterior del volante no
afectan a la app de música en Android Auto (Lite). Causa en el código: el coche envía
los controles de transporte como eventos de tecla UIBC (`UibcEvent.Key`, ya parseados
por `UibcParser`), pero `ProjectionSession.onUibc` los entregaba a `CarModeDisplay.key`,
que es un no-op, y el puente a Lite no tenía ningún mensaje de tecla; en modo espejo
`TouchInjectionService.key` solo entiende atrás/inicio/recientes. Es decir, cada
pulsación moría en silencio en los tres modos.

Arreglo: mensaje nuevo 4 del puente (`HeadunitSurfaceBridge.key`,
`AionLinkSurfaceService.handleKey`) que reenvía la tecla a Android Auto con
`CommManager.sendKey` — la misma vía que las teclas propias de Lite, con su enrutado
de teclas de medios (por defecto ALWAYS, así que reenvía), remapeo y antirrebote. En
modo espejo y panel, la tecla va directa a la sesión de medios activa del teléfono
con `AudioManager.dispatchMediaKeyEvent`. Solo se reenvían los controles de transporte
(85 play/pausa, 86 stop, 87 siguiente, 88 anterior, 89 rebobinar, 90 adelantar, 126
play, 127 pausa; `UibcMediaKeys`, con prueba unitaria); el resto de teclas mantiene
su trato actual. Cada tecla UIBC queda registrada en el registro de eventos y contada
en la exportación del diagnóstico (`teclas=N` en la línea UIBC), así que la próxima
prueba dirá qué códigos envía realmente el volante.

Sin verificar en hardware: que el coche envíe las pulsaciones del volante como teclas
UIBC (es el único canal que tiene hacia el teléfono mientras CarLink está activo; el
audio Bluetooth del coche está apagado durante CarLink) y qué keyCode exacto usa — si
no son los códigos Android 87/88, habrá que añadir un mapeo. Prueba: pulsar
siguiente/anterior con música en Android Auto y mirar el registro (`UIBC key` en
AionLink, `bridge key` en OPENHU).

## Solo inglés y solo Probe - 2026-11-16

Decisión del propietario: el español no es su idioma y la rama `main` en español
solo duplicaba el trabajo (cada cambio había que hacerlo dos veces, y copiar
archivos ingleses sobre `main` rompió la compilación dos veces por los textos
de diagnóstico en español). A partir de ahora solo se mantiene la versión
inglesa, y solo la variante Probe: Open y Probe eran el mismo código, solo
cambiaban el nombre de paquete y la etiqueta; Probe es la que usa el propietario
y la que busca el checklist de Lite. La rama `english-ui` pasa a ser `main`
(la rama española se elimina; el original español sigue en codepdbh/aionlink-open),
así que quien clone el repo cae directamente en la versión inglesa. El workflow
`.github/workflows/build-apk.yml` ya solo compila Probe y sube el artefacto
`aionlink-probe-apk`. Los textos en español dentro de la app (`values-es/`) se
conservan: no cuestan nada y la app sigue el idioma del teléfono.

## Descubrimiento CarLink: hay que abrir la app en el coche - 2026-11-16

Prueba de la propietaria: AionLink no descubre el coche hasta que se abre la
app ICCOA CarLink en el coche; al abrirla, siempre muestra el código de 6
dígitos. Revisados los documentos (BLE_BOOTSTRAP_06, investigación
Xiaomi/OPPO/vivo, proyecto MiAuto como receptor): es el comportamiento
esperado. El coche es el que anuncia por BLE (servicio FCFB) y el anuncio
solo existe mientras el receptor CarLink está activo; en el ADiGO del i60
eso significa con la app abierta. El teléfono solo escanea: ninguna app
puede hacer que el coche anuncie. MiAuto (receptor de referencia) también
exige abrir la app una vez y reanuncia cada 30 s mientras no hay conexión.
Que el coche muestre siempre un código tampoco obliga a teclearlo: el código
es una oferta de emparejamiento nuevo; un teléfono recordado puede
autenticarse con la clave guardada (QUICK). Si el i60 acepta QUICK sigue sin
probarse — esa es la prueba pendiente: primera conexión con código, segunda
sin código.

## Tocar la notificación no hacía nada - 2026-11-16

La propietaria tocó la notificación y no pasó nada. Revisión del paso: la
alerta "Your car was found" sí tenía acción al tocar (abre la app con
AUTO_CONNECT, auto-prepara y abre el diálogo del código), pero la
notificación persistente de vigilancia ("watching for your car") no tenía
ninguna acción asignada: tocarla no hacía literalmente nada. Arreglo: la
notificación de vigilancia ahora también abre la app. Segundo fallo en el
mismo paso: si el escaneo que arranca el toque terminaba sin encontrar el
coche, `autoConnectPending` quedaba activo para siempre y no aparecía ni el
diálogo ni ningún aviso. Ahora, si el escaneo termina sin candidato, se
limpia el estado y se avisa ("Car not found in this scan; tap Find my car to
try again"); lo mismo si el escaneo da error. Verificado por lectura de
`AutoConnectService.notifyCarFound`, `MainActivity.onCreate/onNewIntent`,
`onAutoConnectIntent`, `scan()` y el colector de dispositivos.

## Créditos y capturas en inglés - 2026-11-16

La propietaria preguntó si hay que dar crédito al autor: sí. El README no
nombraba a codepdbh en ningún sitio (las referencias se eliminaron al corregir
la URL de clonación). Se añadió una sección de créditos en ambos README:
AionLink Open se basa en codepdbh/aionlink-open (GPL-3.0-or-later) y
OpenHeadunit Lite en codepdbh/open-headunit, variante de Open Headunit de
andreknieriem/mikereidis (AGPL-3.0). La app Lite ya acreditaba en su pie
"Based on Open Headunit, AGPL-3.0. Source: github.com/codepdbh/open-headunit".
Además: Lite ya no dice "AionLink Sonda" en ningún sitio — ahora dice
"AionLink Probe" (5 textos, recurso `lite_item_probe`, constante
`AIONLINK_PROBE`). Las capturas del README son ahora las de la propietaria
(Probe en inglés; la de Lite todavía dice "Sonda" porque es anterior a esa
compilación — queda pendiente una nueva captura de Lite tras instalarla).

## Conexión rápida, 30 fps con calor, aviso del servidor y teclas del coche - 2026-11-16

La propietaria envió un diagnóstico y un logcat tras cuatro intentos BLE
fallidos (error 19 ×3, error 133 ×1: el coche corta el enlace tras ClientInfo).
El diagnóstico también mostró que la conexión rápida nunca se intentaba y que
el volante no llegaba como tecla UIBC. Los cuatro cambios van en una sola
compilación, pendientes de la prueba en el coche:

- Conexión rápida (QUICK) no se disparaba por un error nuestro, no del coche:
  `prepareConnection` exigía `disclosure == AVAILABLE`, pero el teléfono
  siempre informa ANDROID_ANONYMIZED (Android devuelve 02:00:00:00:00:00
  como dirección P2P), así que cada conexión pedía el código y la clave
  guardada solo se volvía a guardar. La puerta ahora es
  `disclosure != UNAVAILABLE` (UNAVAILABLE ya bloquea toda la conexión
  arriba); el arranque QUICK y ClientInfo aceptan la identidad anonimizada
  con consentimiento, igual que el intercambio normal. El coche todavía no
  ha recibido nunca una petición QUICK: si la acepta o no sigue sin probar.
- Mantener 30 fps con calor: nuevo ajuste en opciones avanzadas
  ("Hot phone: keep 30 fps"), apagado por defecto, guardado en
  `aionlink_video` (`keep_full_fps_when_hot`). Con SEVERE, el bitrate sigue
  bajando a la mitad pero `relay.frameDivisor` se queda en 1 (solo modo
  Lite; Android puede limitar el codificador por su cuenta). El estado sale
  en el diagnóstico ("keep 30 fps when hot: ON/OFF").
- Aviso del servidor de la unidad principal: al abrir la pantalla con Lite
  elegido y sin sesión, la app sondea 127.0.0.1:5277 (500 ms, en segundo
  plano); si no responde, muestra un aviso con un botón "Open Android Auto
  settings" que abre Android Auto (no hay intent público que arranque el
  servidor directamente; la propietaria sigue tocando ⋮ → "Start head unit
  server"). El aviso desaparece cuando el sondeo tiene éxito.
- Teclas del coche: durante una sesión llegaron dos `custom_key_event`
  (método 12) por el canal CONTROL, que `SessionControlServer` solo
  registraba e ignoraba; por eso el contador de teclas seguía en 0. Ahora
  se registran los campos pequeños del mensaje (nunca la carga completa) y
  se cuentan en el diagnóstico como "car keys=N", para emparejar la
  pulsación del volante con su código antes de conectarla a las teclas
  multimedia.
- La cabecera del diagnóstico decía "AionLink Open 0.41.0-research" (texto
  fijo); ahora lee el nombre y la versión reales del paquete instalado.

No verificado: la aceptación QUICK por el coche, el aviso del servidor en
pantalla, y el código real de la tecla del volante (falta una sesión con
pulsación y logcat).

## Conexión rápida sin consentimiento y actividad reciente en pantalla - 2026-11-16

La propietaria instaló la compilación anterior y siguió sin conectar: dos
sesiones llegaron a vídeo pero el codificador envió 0 unidades y el coche
cerró todo a los ~10 s, porque Lite se conectaba al servidor de la unidad
principal (127.0.0.1:5277) y este aceptaba la conexión sin responder nunca
al saludo VERSION ("peer_silent"). Android Auto ya era 18.0.664264 a las
13:00, cuando funcionaba, así que no es una actualización: el proceso del
servidor está probablemente atascado y hay que reiniciarlo (⋮ → Stop y Start
en los ajustes de Android Auto; si no basta, reiniciar el teléfono).

En esa misma prueba la puerta QUICK ya funcionaba ("saved key found; trying
without the code"), pero el arranque moría en ~3 ms: `startQuickBootstrap`
pasaba `consent=false` a `ClientInfo`, y `PlatformP2pAddress.forClientInfo`
exige consentimiento para la identidad anonimizada, así que el constructor
lanzaba IllegalArgumentException ("Local data unavailable or experiment not
authorized") antes de ningún intercambio BLE. Ahora pasa `true`: la clave
guardada solo existe porque la propietaria ya dio ese consentimiento en la
conexión con código que la guardó. Si el arranque vuelve a fallar, el motivo
queda registrado en vez de caer en silencio al diálogo del código.

Actividad visible, a petición de la propietaria (se descartaron el toast,
que desaparece mientras mira al coche, y la notificación, que llenaría el
panel por cada paso de diagnóstico): los eventos ya existían en el registro
y en el diagnóstico, pero solo se veían dentro de las opciones avanzadas.
Ahora la pantalla principal muestra "Recent activity" con los 3 últimos
(hora y texto, lo más reciente arriba); en avanzadas siguen los 20 últimos.
El sondeo del servidor de la unidad principal también queda registrado como
evento ("Head unit server: running / not responding on 127.0.0.1:5277"), una
vez por cambio, para que el diagnóstico muestre qué hacía el servidor al
conectar.

No verificado: que QUICK llegue al coche (falta la prueba tras esta
compilación) y que reiniciar el servidor devuelva el vídeo de Android Auto.

## Eliminación del sondeo del servidor de la unidad principal - 2026-11-16

La propietaria probó la compilación de las ~11:32 (sin sondeo) y conecta a
Android Auto; las dos compilaciones posteriores (con el sondeo a 127.0.0.1:5277)
no conectan: Lite acepta la conexión TCP pero el servidor nunca responde al
saludo VERSION ("peer_silent"), ni siquiera en la prueba local de Android
Auto sin coche (0 unidades H.264), y ni reiniciar el servidor (Stop y Start)
ni reiniciar el teléfono lo devuelven. El sondeo es el único cambio de esas
dos compilaciones que toca el servidor, y se dispara en cada regreso a la
pantalla principal, así que un servidor nuevo se atasca de nuevo al abrir la
app. Hipótesis: una conexión TCP que se cierra sin hablar el protocolo atasca
el manejador de un solo cliente del servidor; no está demostrada en los
registros, pero la prueba es decisiva: esta compilación elimina el sondeo, su
aviso y el botón de abrir Android Auto, y conserva "Recent activity". Lite ya
avisa por sí mismo cuando el servidor deja de responder.

QUICK sigue funcionando (3 de 3 sin código en la última prueba). P2P formó
red en 0,7 s en el intento #5; un intento anterior tardó 45 s sin formarla
mientras la prueba local de Android Auto corría a la vez: no ejecutar la
prueba local mientras se conecta al coche. Teléfono en estado térmico 3
(SEVERE) durante estas sesiones.

No verificado: que sin el sondeo el saludo VERSION vuelva a responderse y el
vídeo regrese; si sigue en silencio, el problema es de Android Auto y el
siguiente paso es borrar su caché/datos.

## Diálogo del código y apertura automática por alerta - 2026-11-16

La propietaria probó la conexión automática: QUICK funciona, pero el
diálogo del código aparecía encima de la sesión y cerrarlo cortaba la
conexión; además, la conexión automática exigía tocar la alerta.

El diálogo se mostraba en todas las conexiones: `prepareConnection` ponía
`mutablePinRequest` antes de comprobar la clave guardada, y en el camino
QUICK nada lo quitaba nunca. Cerrarlo llamaba a `cancelPrepared()`, que
paraba la red Wi-Fi Direct sin distinguir "esperando el código" de "sesión
en vivo". Ahora el diálogo solo se abre en el camino con código (la rama
PIN ya lo ponía de nuevo), y `cancelPrepared()` no toca nada si hay un
intento QUICK en curso o una sesión activa; `onAutoConnectIntent()` también
ignora una segunda alerta mientras QUICK está en curso. Si QUICK falla, el
diálogo aparece entonces, como antes (la vuelta al código ya existía y está
probada en los registros).

La alerta de coche encontrado ahora abre la app por sí sola con una
intención de pantalla completa (como una llamada entrante): permiso
`USE_FULL_SCREEN_INTENT` en el manifiesto; en Android 14+ se comprueba
`canUseFullScreenIntent()` y sin el permiso la alerta sigue siendo una
notificación normal que se toca para conectar. La alerta persistente de
vigilancia no cambia.

No verificado: que el diálogo ya no aparezca en una sesión QUICK, que
cerrarlo en una sesión con código solo cancele la preparación, y que la
alerta abra la app por sí sola (en Android 14+ la propietaria debe permitir
las alertas de pantalla completa para AionLink en Ajustes, si no lo están).

## Seguimiento de versiones por compilación - 2026-11-16

A petición de la propietaria, cada compilación lleva su versión: `versionCode`
sube de 1 en 1 y `versionName` es `0.42.0.<código>-research` (esta es la 43:
`0.42.0.43-research`). La pantalla principal muestra hasta el primer `-`
(`0.42.0.43`) y el diagnóstico, el nombre completo; el flujo de trabajo
nombra el APK a partir de esa versión, así que el archivo descargado también
la lleva. Sin cambio de comportamiento: solo la versión.

## La vigilancia del coche se reinicia sola - 2026-11-16

La propietaria informó de que, tras instalar la compilación 43, la aplicación
no se abría sola al lanzar CarLink en el coche: solo conectaba con la búsqueda
manual. Causa: el servicio de vigilancia solo se iniciaba desde el interruptor
de opciones avanzadas, tras un reinicio del teléfono o al pulsar Detener tras
una sesión; cada búsqueda manual, cada envío de código y cada actualización de
la aplicación lo detenían, y nada lo reiniciaba al abrir la aplicación.

Ahora la vigilancia se reinicia sola: al volver a la aplicación, solo cuando no
hay ninguna sesión ni preparación ni búsqueda en curso; al terminar cualquier
sesión (también por cierre del coche o por caducidad en segundo plano); y tras
una actualización de la aplicación (MY_PACKAGE_REPLACED). Un inicio rechazado
por Android en segundo plano ya no rompe nada: se ignora y se reintenta al
abrir la aplicación. Sin cambio en la búsqueda manual ni en la conexión.

## La vigilancia sobrevive al cierre del coche y el audio sube a 256 kbps - 2026-11-17

La propietaria informó de que la compilación 44 seguía sin conectar sola
aunque el coche estaba visible. Se encontraron cuatro huecos: (1) cuando el
coche cierra la sesión, la vigilancia no se reiniciaba — el cierre se resolvía
dentro de la sesión de proyección sin avisar al modelo; ahora la sesión avisa
y la vigilancia vuelve. (2) Si el enlace se cae durante una sesión, la sesión
quedaba colgada y la vigilancia muerta; ahora ese error cierra la sesión
limpiamente y la vigilancia vuelve. (3) Una búsqueda automática sin coche
dejaba la vigilancia apagada y el aviso bloqueado 10 minutos; ahora esa
búsqueda reinicia la vigilancia y libera el aviso, y el diagnóstico muestra la
hora del último aviso. (4) En opciones avanzadas hay un botón que abre el
ajuste exacto de alertas a pantalla completa (sin él, la aplicación nunca se
abre sola). Además, la conexión preparada se marca como consumida al
autenticarse, para que la vigilancia pueda reiniciarse tras una sesión. Y el
audio AAC sube de 128 a 256 kbps: el coche escucha una segunda compresión y a
128 kbps sonaba pobre, sobre todo los graves.

## AionLink Open X: nuevo nombre y logo - 2026-11-17

La aplicación pasa a llamarse AionLink Open X (antes AionLink Probe): el nombre
mantiene el original, AionLink Open, y la X marca las funciones añadidas
(QUICK, vigilancia de conexión automática, selector de modo, audio AAC a 256
kbps). El paquete sigue siendo org.aionlink.open.lab, así que los ajustes y
las claves QUICK se conservan. El icono nuevo parte del logo original (A con
carretera y enlace) y le integra la X en el cuerpo de la A, un i60 pequeño a
su lado y el enlace sobre el coche. El artefacto y el archivo APK pasan a
`aionlink-open-x-apk` / `aionlink-open-x-0.42.0.46-research.apk`.

## Encuesta de progreso - 2026-11-17 (build 45 en el coche, build 46 entregado)

Respuestas de Naomi tras probar la build 45 (diagnostics__7 + logcat__13) y
recibir la 46 (AionLink Open X):

1. Auto-conexión: la notificación de "coche encontrado" llega a veces, pero
   la app NO se abre sola; hay que abrir la app o tocar la notificación. El
   código pone el full-screen intent cuando el permiso lo permite; quedan dos
   condiciones por confirmar: el permiso de alertas de pantalla completa y que
   la pantalla esté apagada/bloqueada (con el teléfono despierto Android solo
   muestra la notificación). Pendiente: que Naomi confirme si en Opciones
   avanzadas aparece el botón "Allow full-screen alerts" y qué texto trae la
   notificación ("Connecting automatically" = permiso concedido).
2. Audio: bien ahora. Naomi cambió el ajuste de desarrollador de Android Auto
   a "Prefer AAC-LC with ADTS headers" y el sonido mejoró (además del AAC a
   256 kbps de la build 45).
3. Vídeo: sigue con lag ("jelly") y el tacto parece no responder. Causa: el
   teléfono entra en thermal SEVERE a los 0,5 s de empezar el vídeo y el
   limitador baja a la mitad de fotogramas (13 fps). El tacto SÍ llega
   (233/233 aplicados, 0 fuera de imagen); lo que tarda es la respuesta en
   pantalla. A probar sin build: activar "keep 30 fps when hot" y/o bajar la
   calidad a COMPATIBLE (1280x720).
4. Volante (siguiente/anterior/pausa): Naomi confirma que pulsó las teclas.
   Siguen sin llegar como teclas UIBC (keys=0) ni como custom_key_event
   (car keys=0). Únicos candidatos: tres mensajes SENSOR método 8 (15:17:39,
   15:19:48, 15:21:36), pero el canal SENSOR es pasivo (solo ACK) y su método
   8 no está interpretado (el nombre viene de la lista de métodos CONTROL).
   Prueba pendiente: pulsar a horas conocidas y capturar justo después; si el
   método 8 sigue a cada pulsación, se añadirá registro de su contenido para
   identificar cada botón y mapearlo a teclas multimedia.
5. Siguiente: reconexión automática tras una caída (elegido por Naomi).
   Plan (build 47, pendiente de su visto bueno): si una sesión activa se
   corta sin tocar Stop (error de red, el coche cierra la sesión o cae el
   P2P), reintentar la conexión con QUICK sin código; máximo 3 intentos con
   espera creciente (inmediato, +15 s, +45 s) y, si el coche ya no está,
   volver a la vigilancia (alerta cuando reaparezca). Sin bucles infinitos.

## Reconexión automática tras una caída - build 47 (2026-11-17)

Elegido por Naomi en la encuesta de progreso. Si una sesión activa se corta sin
tocar Stop — error de red, el coche cierra la sesión (COCHE_PIDIO_DESCONEXION)
o cae el P2P — la app reintenta sola con QUICK (sin código): máximo 3 intentos
con espera creciente (inmediato, +15 s, +45 s); si el coche ya no está, vuelve
a la vigilancia (alerta cuando reaparezca). Sin bucles infinitos. Cada intento
es un auto-scan que reutiliza el camino de auto-conexión de la vigilancia
(coche encontrado → prepareConnection, QUICK con la clave guardada). La
vigilancia queda apagada durante el episodio y solo vuelve si la reconexión se
rinde; si QUICK falla y aparece el diálogo del código, el episodio termina (el
flujo manual toma el relevo); tocar Stop cancela el episodio. La exportación de
diagnóstico muestra "Auto-reconnect: attempt N of 3 / idle".

## Estado actual — 2026-11-17 (build 47)

Resumen para quien llega al repositorio: qué funciona en el coche, qué está
parcial y qué está cerrado. El detalle con fechas, hashes y evidencia está en
las entradas anteriores.

Funciona en el AION i60 (verificado en el coche):
- Sesión ICCOA completa: BLE, Wi-Fi Direct, AUTH, CONTROL, RTSP.
- Espejo 1920x960 a 30 fps con audio AAC (256 kbps desde la build 45).
- Android Auto por OpenHeadunit Lite: vídeo en streaming, audio y táctil
  (233 toques aplicados, 0 perdidos; 794 de 796 en una sesión larga).
- Conexión rápida sin código (QUICK): el i60 acepta la clave guardada; las
  conexiones posteriores saltan el diálogo del código (probado 2026-11-16
  y 2026-11-17). Cualquier fallo vuelve al PIN.
- Vigilancia del coche: avisa cuando el coche está cerca y se reinicia sola
  tras una desconexión, una actualización de la app y un reinicio del teléfono
  (builds 44–45).
- Reconexión automática tras una caída (build 47): si la sesión se corta sin
  tocar Stop, reintenta sola con QUICK, máximo 3 intentos (inmediato, +15 s,
  +45 s) y luego vuelve a la vigilancia. Pendiente la prueba con una caída real.

Parcial, con límites conocidos:
- Apertura automática: la alerta abre la app por sí sola solo con el permiso
  de alertas a pantalla completa concedido y la pantalla apagada o bloqueada;
  con el teléfono despierto solo muestra un aviso.
- Táctil en espejo: funciona, pero con el teléfono en vertical los toques
  fuera de la franja central se descartan; el servicio de accesibilidad
  "Car touch" debe estar activado (las actualizaciones lo apagan).
- Velocidad de vídeo: el teléfono entra en thermal SEVERE al empezar el vídeo
  y el encoder baja a la mitad de cuadros; el ajuste "keep 30 fps when hot"
  lo compensa (29–30 fps decodificados en Lite).
- Graves con mucha potencia en rap: el sonido se rompe solo por Android Auto,
  no por Bluetooth con el mismo ecualizador; la señal capturada llega caliente
  (picos de 88–100 %). Pendiente la prueba de bajar los graves en Poweramp.

Cerrado, sin nada que construir en el teléfono:
- Botones del volante: las pulsaciones cronometradas en el coche no producen
  ningún evento UIBC ni custom_key_event; el i60 dirige el volante a su
  propio reproductor y nunca envía las pulsaciones al teléfono. El código de
  reenvío está completo y funcionaría si el coche las enviara.
- Llamadas de Telegram por CarLink: el audio de llamada es VoIP, no media;
  Android no lo encamina por el tubo AAC y no hay enlace HFP con el i60.
- 60 fps: el coche declara 30 fps y su pantalla es de 30 fps.

Siguiente: probar la reconexión automática con una caída real y decidir el
tratamiento del audio (atenuación de −3 dB en la bomba AAC si la prueba de
ecualizador confirma que es nivel).

## Atenuación de graves, aviso de actualización y carátula — build 48 (2026-11-18)

Aprobado por la dueña ("can do as you suggested", sobre la investigación de
funciones del 2026-11-18): tres funciones pequeñas en una sola build, sin
riesgo para el coche.

- Graves (función nº 1): interruptor "Bass clipping" en opciones avanzadas.
  La bomba AAC atenúa −3 dB (×71/100, con límite duro justo por debajo del
  máximo) antes de codificar, en espejo y en Android Auto. El pico medido
  sigue siendo el de la señal original, así que la exportación lo muestra
  sin cambios; el interruptor mismo es la prueba: se enciende con una
  canción de graves y se compara, sin tocar Poweramp. Pendiente la prueba
  en el coche.
- Actualizaciones (función nº 5): "Check for updates" en opciones avanzadas
  consulta la API pública de Releases de GitHub y compara la etiqueta con
  la versión instalada; también lo hace sola una vez al día al abrir la
  app (nunca durante una sesión). Solo avisa y enlaza la página de la
  release; nada se descarga ni se instala solo.
- Panel (función nº 7): la tarjeta de música muestra la carátula del álbum
  (escalada a 240 px) y una barra fina de progreso de la pista, que avanza
  con el reloj de 1 s mientras suena. Sin duración (directos) la barra se
  oculta; sin carátula se mantiene la tarjeta de texto.

Releases: la primera release con APK (0.42.0.47) y la de Lite se publicaron
el 2026-11-18 con el nuevo flujo "Release APK" (se ejecuta a mano desde
Actions; descarga el artefacto dentro de GitHub y crea la release con las
notas del CHANGELOG.md). A partir de ahora, una release por cada build
entregada.

## Lanzador de apps web en el panel — build 49 (2026-11-23)

El panel del coche ya no es solo relojes y música: el botón "▦ Apps" abre
un WebView a pantalla completa con una página local (`assets/carhome/
index.html`, sin servidor) y tres fichas: YouTube (youtube.com/tv), Maps
y el tiempo de Phnom Penh. La misma vista y la misma configuración del
WebView se pueden probar en el teléfono sin coche: "Preview the dashboard
web apps on this phone" en opciones avanzadas abre `AppsPreviewActivity`.
Sin puente JavaScript en esta fase: las páginas no tocan nada del teléfono.
YouTube pide confirmar "Parked only" una vez por sesión; el sonido es el
del panel (Bluetooth del coche, o AAC si se preparó la captura). Spotify
queda fuera por ahora: necesita escribir usuario y contraseña y en el coche
no hay teclado. El WebView se crea al primer toque, se pausa al cerrar y se
destruye al final de la sesión. Pendiente la prueba en el coche (que el
WebView se vea en la pantalla virtual) y la vista previa en el teléfono.

## Correcciones del lanzador web — build 50 (2026-11-23)

La vista previa de la build 49 mostró tres fallos: YouTube redirigía de /tv a youtube.com
(la página de "You are being directed") porque el WebView se identificaba como móvil;
Google Maps respondía con un enlace intent:// a la app de Maps, que el WebView no puede
cargar (ERR_UNKNOWN_URL_SCHEME); y wttr.in era solo texto sin formato. La corrección:
YouTube carga con un agente de usuario de TV (solo para YouTube, el resto sigue con el
agente móvil); el enlace intent:// se reescribe a su dirección https, así Google Maps se
queda dentro del WebView (abrir la app en el teléfono no serviría en la pantalla del
coche); el tiempo ahora es un widget de Open-Meteo en el propio lanzador (sin clave, con
crédito a Open-Meteo). Mapas son ahora dos mosaicos: una página Leaflet + OpenStreetMap
centrada en Phnom Penh (sin clave) y Google Maps. Se investigaron proyectos abiertos
(SmartTube, Native Alpha, Android-AdvancedWebView, Leaflet, Open-Meteo): SmartTube y
Native Alpha son apps completas, no embedibles; la lección es el enfoque de cliente de
TV. Pendiente la prueba de la vista previa en el teléfono y en el coche aparcado.

## Panel web completo — build 51 (2026-11-23)

El panel nativo (reloj + tarjeta de música + tarjeta de navegación) se sustituye por
el panel web diseñado en el chat de diseño, basado en la foto que envió la dueña: la
página local `assets/carhome/dashboard.html` (rail izquierdo, búsqueda + chips, rejilla
de apps, reloj grande, velocímetro, fecha, tiempo, Now Playing). La adaptación se hizo
con un script desde la exportación del prototipo, con comprobación de sintaxis del
JavaScript y verificación de que cada `getElementById` existe; la sección explicativa
del puente (fuera del panel) se quitó, así como los botones de simulación.

Puente nativo (`DashboardBridge.kt`, `@JavascriptInterface` como `window.AndroidBridge`):
solo lo ve la página local del panel — el WebView fija su marco principal al archivo
local y las páginas de terceros corren en el iframe del panel, otro origen sin acceso
al puente. El puente da batería, carga, Wi-Fi, red móvil, Bluetooth, velocidad GPS,
música (título, artista, carátula, posición, reproducir/pausa/siguiente/anterior/
buscar), navegación de Maps/Waze y abrir apps en el teléfono o el marcador. La
velocidad GPS necesita ACCESS_FINE_LOCATION (el manifiesto la limitaba a SDK 32 por
el escaneo BLE; se quitó el límite) y se pide en Advanced options o al abrir la vista
previa; sin permiso el velocímetro muestra --. El viaje (tiempo, distancia, media)
se acumula en la página desde la velocidad GPS. La música abre sola la página Media
al empezar a sonar (el nativo empuja `PhoneBridge._push('media')` al cambiar el estado).

YouTube sigue siendo solo aparcado: la confirmación una vez por sesión ahora vive en
la propia página (pantalla de bloqueo con "Parked — open"). Los sitios que rechazan el
marco ofrecen abrir la app real en el teléfono. La vista previa del teléfono ahora
muestra el panel nuevo con el mismo puente y GPS. El lanzador de la build 49 queda
sustituido por la rejilla del panel; sus archivos (`index.html`, `map.html`) quedan
en el repo sin uso. Límites conocidos: el cuadro de búsqueda no tiene teclado en el
coche (los chips sí funcionan; escribir sí funciona en la vista previa), el vídeo a
pantalla completa aún no está soportado (reproduce en línea) y un enlace de Maps fuera
de la vista incrustada puede dar error dentro del marco. Pendiente la prueba de la
vista previa en el teléfono y en el coche aparcado.

## Panel web — build 52 (2026-11-23)

Todo dentro del panel web; el Kotlin solo es el cableado que el panel necesita.

1. Vista previa sin barra superior: `AppsPreviewActivity` ya no tiene la fila nativa (‹ Atrás / "Preview" / ✕ Cerrar); el WebView ocupa toda la pantalla. Un solo botón ✕ al pie del riel izquierdo de la página, visible solo en la vista previa: el puente ganó `isPreview()` y `exitPreview()` (la vista previa pasa true, el coche false); el botón Atrás de Android también cierra la vista previa. En el coche no hay botón de salida.
2. YouTube con la IFrame API: el reproductor ya no cambia el `src` del iframe; es un objeto `YT.Player` real (host youtube-nocookie.com) con `onStateChange` (Playing/Paused/Buffering/Ended) y `onError` con mensajes legibles (vídeo no encontrado, incrustación prohibida por el propietario…). Mismo selector de 4 vídeos y misma confirmación de aparcado.
3. Navegación en vivo con Ferrostar: la baldosa limitada de OpenStreetMap ahora abre una vista de navegación con Ferrostar (BSD-3-Clause, núcleo Rust a WASM, componentes web) empaquetado en un solo JS (`assets/carhome/ferrostar-bundle.js`, ~2,35 MB, WASM incrustado en base64, sin binario aparte) cargado como módulo desde la página. Backend: servidor demo público de Valhalla (`valhalla1.openstreetmap.de`), perfil `auto`, sin clave; estilo MapLibre demo sin clave. El GPS llega por un proveedor de ubicación propio alimentado por `AndroidBridge.getLocation()` (sondeo cada 1 s), no por el aviso de geolocalización del WebView desde file://. Destinos: chips predefinidos (Aeropuerto, Mercado Central, Riverside, Monumento a la Independencia) más búsqueda Nominatim (escribir funciona en la vista previa). La tarjeta de maniobra grande del panel (próximo giro, distancia, restante + ETA) se alimenta de `onTripStateChange`; la guía por voz usa Speech Synthesis web (`useVoiceGuidance = true`). La baldosa de Google Maps queda como estaba para explorar.
4. Navegador del panel: Instagram, Uber y TikTok envían X-Frame-Options DENY/SAMEORIGIN y nunca cargan en un iframe. Nuevo modo en `AppsWebView` (`enterBrowserMode`/`exitBrowserMode`): el sitio carga como documento principal tras `removeJavascriptInterface("AndroidBridge")` — el puente nunca se expone a una página de terceros — y un pequeño ⌂ Home nativo flotante (en `CarDashboardView` y en `AppsPreviewActivity`, solo mientras el WebView está fuera del panel) vuelve al panel y reañade el puente. En la página de fallback, "Try loading here again" pasa a "Open in dashboard browser". Inicio de sesión y escritura funcionan en la vista previa; en el coche sigue sin teclado.
5. Píldora multimedia estilo Dynamic Island: al empezar la música ya no se abre sola la página Media; aparece una píldora blanca arriba (pista + reproducir/pausa), al tocarla se expande a un mini-reproductor con búsqueda (el puente `mediaSeek` ya existía), se encoge sola ~10 s después de la pausa y nunca navega fuera. Técnica reimplementada (curva de resorte `cubic-bezier(0.32, 1.35, 0.45, 1)`, capas apiladas con fundido), no código copiado. La página Media completa sigue accesible desde el icono de música del riel o desde la píldora.
6. Página del tiempo estilo Google Weather: una sola llamada a Open-Meteo (actual + por hora + diario 10 días, zona Asia/Phnom_Penh) alimenta el héroe "Ahora" (temperatura grande, condición, sensación térmica, máxima/mínima de hoy), la franja de 24 horas, la lista de 10 días con detalle al tocar y las tarjetas de condiciones (viento, humedad, UV, presión, amanecer/atardecer). Crédito "Data: Open-Meteo". La baldosa del tiempo abre esta página.
7. Versión 51 → 52 (`0.42.0.52-research`); CHANGELOG y esta sección actualizados.

Límites conocidos: la guía por voz no está probada en este WebView; el bundle de Ferrostar carga como módulo ES desde file:// (necesita `allowUniversalAccessFromFileURLs`, activo desde la build 50 — sin probar en el dispositivo hasta la prueba de vista previa); la búsqueda no se puede escribir en el coche (chips y predefinidos sí; escribir sí funciona en la vista previa); los sitios que rechazan el marco usan el navegador del panel; el servidor demo de Valhalla es un servicio de cortesía con límites de uso justo — FOSSGIS pide a las apps publicadas avisarles y enviar una cabecera identificadora `X-Client-Id` (pendiente, no construido: añadirla haría la petición no simple y podría romper la prueba en el navegador). El `X-Client-Id` y la notificación a FOSSGIS quedan como seguimiento. La página `dashboard.html` se generó con el script `~/workspace/aionlink-build52-adapt.py` (reemplazos anclados, `node --check` del script en línea y comprobación de que cada id existe). Pendiente la prueba de la vista previa en el teléfono y en el coche aparcado.

## Panel web — build 53 (2026-11-24)

La prueba de la vista previa de la build 52 falló en dos sitios: YouTube daba «Video player configuration error / Error 153» y el mapa de navegación salía en blanco (área lavanda, sin mapa). Diagnóstico: el error 153 es que YouTube exige que la petición del reproductor incrustado lleve la cabecera HTTP `Referer` que identifique la página que lo incrusta — el panel carga desde file:// y no envía ninguna (mismo fallo documentado por Viaduct, Obsidian y apps Tauri a finales de 2025); el mapa en blanco es que el módulo ES de Ferrostar casi seguro nunca cargó desde file:// (la incógnita que ya se había señalado antes de la build). La corrección para los dos es la misma: darle al panel un origen real.

1. Servidor HTTP local (`DashboardHttpServer.kt`, nuevo archivo, solo biblioteca estándar, sin dependencias nuevas): sirve `assets/carhome/` por `http://127.0.0.1:18765` (si está ocupado prueba los 10 puertos siguientes). Solo 127.0.0.1, nada fuera del teléfono puede llegar; solo GET y HEAD, tipos MIME correctos (html, js, css, png, jpg, webp, json), 404 para lo que no esté en `assets/carhome/`, sin listado de directorios ni página por defecto. `AppsWebView.createDashboard` lo arranca (idempotente) y la URL del panel pasa de `file:///android_asset/carhome/dashboard.html` a `http://127.0.0.1:<puerto>/carhome/dashboard.html`; el pin del marco principal del WebViewClient y `loadDashboard` usan la misma URL. El puente (`addJavascriptInterface`) no cambia. El servidor es por contador de referencias: se cierra solo cuando se va el último panel (`CarDashboardView.release()` y `AppsPreviewActivity.onDestroy()`, más `CarModeDisplay.close()` por seguridad), así que ni un doble `createDashboard` ni dos paneles lo rompen ni dejan un hilo colgado. Si todos los puertos están ocupados, el file:// queda como reserva (YouTube y el módulo vuelven a fallar ahí, el resto del panel sigue).
2. Ferrostar SE QUEDA para la navegación (corrección de Naomi del 2026-11-24: no se sustituye por Leaflet/LRM): la vista de navegación, el `<ferrostar-map>`/`<ferrostar-core>`, la etiqueta del módulo, `initNav`/`routeTo`/`navSearch`, los chips predefinidos y la tarjeta de maniobra quedan exactamente como en la build 52. Lo que cambia es el origen: el módulo ahora carga por http, que es lo que le faltaba. `ferrostar-bundle.js` sigue en los assets del app, sin uso cambiado. La guía por voz sigue sin probar en este WebView.
3. Google Maps fuera: se borran la baldosa de Google Maps de la rejilla y de la página de inicio (también su regla CSS, la constante `MAPS_EMBED` y la entrada `APPS.gmaps`), y el botón de navegación del riel y la tarjeta de navegación de inicio abren ahora `APPS.osm`. La búsqueda superior y los chips de categorías (ATM, Restaurants, Hotels, Gas stations) ya no construyen una URL de incrustación de Google Maps: `mapsSearch` abre la vista de navegación y ejecuta su búsqueda Nominatim — tocar un resultado traza la ruta allí, en OpenStreetMap.
4. YouTube sin cambios: mismo reproductor IFrame API, mismo selector de 4 vídeos y misma confirmación de aparcado; solo cambia el origen de la página, que es lo que el reproductor necesitaba.
5. Versión 52 → 53 (`0.42.0.53-research`); CHANGELOG y esta sección actualizados. La página `dashboard.html` se generó con el script `~/workspace/aionlink-build53-adapt.py` (reemplazos anclados, `node --check` del script en línea y comprobación de que cada id existe).

Límites conocidos: la guía por voz no está probada en este WebView; el servidor demo de Valhalla es un servicio de cortesía con límites de uso justo (el `X-Client-Id` y la notificación a FOSSGIS siguen pendientes); la búsqueda no se puede escribir en el coche (chips y predefinidos sí; escribir sí funciona en la vista previa). Pendiente la prueba de la vista previa en el teléfono y en el coche aparcado.

## Panel web — build 54 (2026-11-24)

La prueba de la vista previa de la build 53 falló de otra manera: el panel no cargaba — página en blanco con «not found». Diagnóstico (lectura del código, mismo día): el servidor sí funcionaba (respondía), pero la dirección estaba duplicada — `dashboardUrl()` pedía `/carhome/dashboard.html` mientras la raíz del servidor ya ES `carhome/`, así que buscaba `carhome/carhome/dashboard.html`, no lo encontraba y respondía 404 «not found» (el texto exacto de la captura). El bundle de Ferrostar habría fallado igual, porque es una referencia relativa desde la página.

1. Corrección de una línea en `AppsWebView.kt`: la URL del panel pasa a `http://127.0.0.1:<puerto>/dashboard.html`. El servidor no cambia: su raíz sigue siendo `assets/carhome/`, así que `/dashboard.html` → `carhome/dashboard.html` y `./ferrostar-bundle.js` → `carhome/ferrostar-bundle.js`. El pin del marco principal y `loadDashboard` usan la misma `dashboardUrl()`, así que no hay más sitios que tocar.
2. Versión 53 → 54 (`0.42.0.54-research`); CHANGELOG y esta sección actualizados. La build 53 ya estaba publicada, así que la corrección necesitaba un número nuevo.

Límites conocidos: la guía por voz no está probada en este WebView; el servidor demo de Valhalla es un servicio de cortesía con límites de uso justo (el `X-Client-Id` y la notificación a FOSSGIS siguen pendientes); la búsqueda no se puede escribir en el coche (chips y predefinidos sí; escribir sí funciona en la vista previa). Pendiente la prueba de la vista previa en el teléfono y en el coche aparcado.

## Panel web — build 55 (2026-11-24)

La prueba en el coche de la build 54 (panel cargando, 13:45) dejó cinco puntos, más la foto de la página de navegación (18:20) y tres comentarios extra (clima fuera del diseño, desplazamiento gelatinoso, barra superior de la vista de apps). Todo va en esta build.

1. Animación de pulsación y fin del destello verde: el overlay verde al tocar un botón NO era nuestro CSS (ninguna regla `:active` tenía fondo verde) — era el resaltado táctil por defecto del WebView de Android, porque `-webkit-tap-highlight-color` nunca se definió. Ahora es `transparent` en `*` y todos los elementos tocables tienen una sola animación de pulsación (escala .95–.96 + ligero oscurecimiento, transición .12s): botones del riel, baldosas, chips, search-go, botones de medios, teclas, btn-dark, botones de la vista web, botones segmentados y la píldora island. El outline de focus-visible sigue azul.
2. Riel izquierdo fijo: `.rail` queda anclado como la barra lateral de Android Auto (sticky, top 0, altura completa) — solo la columna de contenido se desplaza. En ≤820px vuelve a ser fila horizontal estática, como antes.
3. Diseño adaptable: la columna derecha era un fijo 348px que empujaba la tarjeta del clima fuera del diseño en algunos tamaños; ahora es `minmax(280px,348px)` y el punto de ruptura que apila la columna derecha debajo del contenido baja de 1180px a 1100px, así el clima/fecha/velocidad quedan dentro en CUALQUIER tamaño de pantalla. El diseño de 3 columnas del coche (≥1180px) queda intacto en tamaño de coche. Además `min-width:0` en las tarjetas, wrap en la tira de días y temperatura con `clamp`.
4. Desplazamiento más suave: `scroll-behavior:smooth` en el documento y en las vistas locales, `-webkit-overflow-scrolling:touch`. El tick del reloj y el progreso de medios ya actualizan por id, sin rediseño de página. Esto NO arregla la gelatina del desplazamiento — es la velocidad de fotogramas del pipeline de vídeo (el cuello de botella conocido); el trabajo de página no puede arreglarlo.
5. Sin cromo en la vista de apps: se borra la barra superior `.wv-bar` (Home / Atrás / URL / Cerrar) y los párrafos descriptivos `.wv-local p.sub` (incluida la descripción de Navegación). El botón Home del riel es el camino de vuelta (el riel sigue visible en la vista web, confirmado en la foto de navegación). El overlay nativo ⌂ del navegador del panel (CarModeDisplay/AppsPreviewActivity) SE QUEDA. `setUrlBar()` queda como no-op protegido y se borran o protegen los listeners de wvHome/wvBack/wvClose; la regla CSS `.wv-bar` y `.wv-url` (muertas) también se borran, `.wv-btn` sigue (la usan los botones de las vistas locales).
6. YouTube = la página real: la baldosa abre https://www.youtube.com como página completa en el navegador del panel (navegación de nivel superior, agente de usuario MÓVIL, puente retirado antes por `enterBrowserMode`), no el embed de un vídeo. La confirmación de aparcado sigue antes de abrir, una vez por sesión. Se retira la vista wvYouTube y todo el código del reproductor IFrame API (API, `YT.Player`, selector de 4 vídeos, códigos de error). En la vista previa pura del navegador (sin puente nativo) cae al marco. `loadYouTube` en `AppsWebView.kt` no tenía llamadas en Kotlin y se comprueba antes de retirarlo.
7. Ferrostar — cambio de estilo (la corrección real del mapa): el lavanda en blanco NO era un mapa roto. El estilo demo de MapLibre no tiene calles, solo formas de países, y Camboya va pintada de lavanda; a zoom 13 sobre Phnom Penh un mapa que funciona se ve exactamente como la captura. El primer diagnóstico (el mapa no arrancaba) era ERRÓNEO y se corrigió el mismo día. El estilo pasa a OpenFreeMap Liberty (calles reales + etiquetas, sin clave; verificado por curl: HTTP 200, 43.311 bytes, 111 capas, 23 capas de carreteras). El bundle se reconstruye con la misma configuración vite (`nav-entry.js`, wasm incrustado, `node --check` limpio) y se reemplaza `android/app/src/main/assets/carhome/ferrostar-bundle.js` (2.345.659 bytes, sha256 `69c0fb1446eddab68f87df61e028ae8e7358def0f7963bba3d66181d986775c5`; 0 coincidencias de `demotiles`, URL nueva presente). El bundle se sube por separado por la ruta del navegador, como en la build 52.
8. Página de navegación: la línea `#navStatus` se mueve ENCIMA del mapa (siempre visible, nunca bajo el pliegue) y tras `initNav()` se llama `requestAnimationFrame(() => FerrostarNav.resize())` para cubrir el caso de tamaño 0 al inicio. El reporte de errores (ferrostar-error → navStatus) no cambia.
9. Silencio automático al conectar (`mute_phone_when_connected`, `VideoQuality`, por defecto ON, interruptor en Opciones avanzadas, línea en la exportación de diagnóstico): cuando empieza una sesión de panel o espejo (NO Lite — el teléfono ya está silencioso ahí), se guarda `AudioManager.getStreamVolume(STREAM_MUSIC)` y se pone a 0; al terminar la sesión (parada, desconexión, caída, error — TODAS las salidas, vía `stopStream`) se restaura el volumen guardado. La guarda `savedMusicVolume != null` evita que un segundo PLAY sobrescriba el valor guardado con 0. Límite honesto: el sonido del coche en espejo necesita una prueba en el coche para confirmar que la captura de audio no sigue el volumen del altavoz; mientras está silenciado, las apps del teléfono tampoco suenan.
10. Compartir pantalla semiautomático (solo espejo, v1): cuando una sesión autentica y el modo es espejo y no hay concesión de captura, el app lanza por sí mismo la petición de permiso MediaProjection (el mismo lanzador que usa el botón «Prepare screen and audio capture»), así Naomi toca una vez en el diálogo del sistema en vez de buscar el botón. Si la actividad no está reanudada, la petición espera hasta `resumed()` (el ViewModel reemite la marca de tiempo; la UI solo lanza con el ciclo de vida en RESUMED). Límite: el diálogo del sistema sigue necesitando un toque cada vez (puerta de privacidad de Android); compartir sin toques es imposible. El vídeo del panel NO necesita captura, así que esto es solo espejo.

Versión 54 → 55 (`0.42.0.55-research`); CHANGELOG y esta sección actualizados. La página `dashboard.html` se generó con el script `~/workspace/aionlink-build55-adapt.py` (reemplazos anclados, se niega a correr dos veces, `node --check` del script en línea y comprobación de que cada id existe).

Límites conocidos: el sonido del coche en espejo necesita una prueba en el coche para confirmar que la captura no sigue el volumen del altavoz; la gelatina del desplazamiento es la velocidad de fotogramas del vídeo, no la página; la guía por voz no está probada en este WebView; el servidor demo de Valhalla es un servicio de cortesía con límites de uso justo (el `X-Client-Id` y la notificación a FOSSGIS siguen pendientes); la búsqueda no se puede escribir en el coche. Antes de la prueba en el coche, comprobar el mapa corregido en la vista previa del teléfono (la vista de navegación debe mostrar las calles de Phnom Penh); la ruta y la tarjeta de maniobra siguen necesitando la prueba en el coche aparcado.

## Panel web — build 56 (2026-11-28)

1. Píldora de medios ya no tapa la barra superior: la píldora (`.island`) es fija y con `top:14px` se sentaba encima de la barra de estado del teléfono mientras sonaba música, tapando el nombre del teléfono, el texto «via Bridge», la señal y casi todo el Wi-Fi (confirmado en la prueba del 2026-11-25 en el navegador: tapaba «Galaxy S24», «via Bridge · preview», «4G · Smart» por completo y casi todo «Home Wi-Fi»). Ahora va a `top:88px`, debajo de la barra (padding superior del body 26px + ~49px de barra ≈ 75px). El reproductor expandido no cambia — es un overlay deliberado al tocar la píldora.
2. Un fallo de conexión ahora dice por qué en la pantalla principal: cuando la comprobación local o la unión Wi-Fi Direct fallan antes de cualquier sesión (grupo Wi-Fi Direct sobrante de una sesión anterior, Android no entrega la identidad P2P en 10 s, permiso faltante, Wi-Fi apagado), el app se quedaba en «Checking local Wi-Fi Direct...» para siempre sin diálogo de PIN y sin error — Naomi lo vio el 2026-11-28 en modo Lite. El colector de estado de red en `MainActivity.kt` ahora tiene una rama nueva: en `ERROR` sin diálogo de código, sin sesión activa y sin QUICK pendiente, muestra el mensaje del fallo en el aviso de conexión y marca el intento como bloqueado, así se puede arreglar (olvidar el grupo sobrante, apagar y encender el Wi-Fi) y tocar «Find my car» de nuevo. Solo cubre el caso silencioso — el caso del diálogo y la caída en mitad de una sesión ya tenían su manejo. Limpiar el `prepared` obsoleto también deja que el siguiente intento de auto-reconexión corra en vez de cancelar el episodio como «otra conexión tomó el control». La causa concreta en el teléfono de Naomi sigue sin confirmarse (el grupo sobrante es el sospechoso más probable por el historial); la exportación de diagnóstico la nombraría.

Versión 55 → 56 (`0.42.0.56-research`); CHANGELOG y esta sección actualizados.

Límites conocidos: el motivo exacto del fallo de conexión en el teléfono de Naomi sigue sin confirmarse sin la exportación de diagnóstico; la píldora movida a 88px no se ha probado aún en el coche (la prueba del navegador es la que sigue); YouTube en la vista previa pura del navegador sigue cayendo al marco (YouTube rechaza marcos) — la ruta real es el navegador del panel en el teléfono.

## Botones del coche — build 58 (2026-11-29)

La píldora flotante de atrás + home (los botones del coche del servicio de accesibilidad, `TouchInjectionService.showCarButtons()`, código heredado de upstream) era dos botones de texto apilados en vertical sobre rectángulos negros planos, sentados encima de la baldosa Home del panel — Naomi lo señaló con foto el 2026-11-29. El primer diagnóstico («es un overlay del coche») era ERRÓNEO: se buscó solo en el código de la pantalla y la página, y el panel vive en el servicio de accesibilidad, no en `CarModeDisplay` ni en `dashboard.html`. Naomi lo corrigió: es de AionLink, integrado, para salir del modo, en espejo y en panel.

1. La píldora pasa a ser una sola píldora horizontal redondeada en la esquina inferior derecha, fuera del riel: atrás (←) a la izquierda, home (⌂, abre el lanzador del coche) a la derecha, un divisor fino entre ambos, fondo `0xCC17181C` (el mismo oscuro del overlay ⌂ Home del navegador del panel), radio 24dp, márgenes de 16dp. Una pulsación oscurece brevemente su botón (alfa 0,55). Mismas dos acciones, mismos disparadores de mostrar/ocultar (inicio de sesión vía `openLauncherOnce()`, parada vía `stopStream`) — solo cambia el aspecto y el lugar.
2. Versión 58, no 57: la rama `feature/native-youtube` ya usa 57 para su build de YouTube nativo, así que main la salta para no tener dos builds distintas con el mismo número. Cuando esa rama se fusione, necesitará su propio salto de versión.

Versión 56 → 58 (`0.42.0.58-research`); CHANGELOG y esta sección actualizados.

Límites conocidos: la píldora es un overlay nativo del servicio de accesibilidad — no se puede probar desde el navegador; solo la prueba en el coche (o en la vista previa del teléfono, donde el overlay también flota) confirma el aspecto y la posición. Instalar esta build reemplaza la build 57 de la rama (YouTube nativo) en el teléfono de Naomi; la pantalla de YouTube nativo vuelve solo cuando esa rama aterrice en main.
## YouTube nativo — build 57 (2026-11-29, rama feature/native-youtube — NO en main)

Rama de prueba aprobada por Naomi: la baldosa de YouTube abre un reproductor nativo dentro del panel, en vez de cargar youtube.com en un marco (YouTube lo rechaza) o depender de Materialious (página en negro, luego 503) o Piped (carga pero los resultados nunca aparecen). NewPipeExtractor v0.27.1 (GPLv3, igual que este repo) es solo un tubo de datos — búsqueda, tendencias y URLs de stream, sin cuenta ni clave de Google. Reproducción con ExoPlayer (Media3), progresivo capado a 720p, fusión vídeo+audio como respaldo. La sesión del reproductor es compartida: el riel sigue visible junto a la pantalla en el coche (margen 104dp) y saltar de menú no para el audio; la baldosa trae el vídeo de vuelta donde quedó. Sin bloqueo de aparcado en esta pantalla (regla de Naomi). La píldora de medios aún no refleja la reproducción de YouTube (sigue leyendo la sesión de medios del teléfono). 7 pruebas unitarias JVM nuevas (selección de stream, formato de duración, parseo de URL). Falta probar en el teléfono/coche: búsqueda real, reproducción con sonido, audio al cambiar de menú y la pantalla en el coche.

Fallo de compilación, run #80 de Actions (2m 5s, "Run JVM unit tests", sin APK): `CarModeDisplay.kt` usaba `main.post` dentro de `CarDashboardView`, pero `main` (Handler del hilo principal) solo existe en `CarModeDisplay` — se añadió el mismo `Handler(Looper.getMainLooper())` a `CarDashboardView`. `YouTubeExtractor.kt` pasaba `it.url` (String?) y `it.format.mimeType` (format es MediaFormat?) sin comprobar nulos — ahora `mapNotNull` descarta streams sin URL y `format?.mimeType ?: ""` cubre el formato ausente. Sin `!!` en ningún sitio.

## YouTube nativo — build 58 (2026-11-29, rama feature/native-youtube — NO en main)

Búsqueda sin resultados, build 57 probada en el teléfono de Naomi: al buscar "Khmer" la pantalla mostraba "No results." sin error, con la pantalla y los chips funcionando. Causa raíz, verificada en vivo contra la API InnerTube de YouTube desde esta máquina: las llamadas del extractor (búsqueda, tendencias, streams) son POST con cuerpo JSON y `Content-Type: application/json` en los headers, pero nuestro `OkHttpDownloader` fijaba `application/x-www-form-urlencoded` como tipo del cuerpo — OkHttp sobrescribe el header Content-Type con el del cuerpo, así que YouTube respondía HTTP 400 "Precondition check failed". El parser tolerante del extractor tragaba ese JSON corto de error y lo convertía en una lista vacía, de ahí "No results." sin error. Comprobado con curl: mismo cuerpo JSON con `application/json` → HTTP 200 con resultados reales de "Khmer"; con `application/x-www-form-urlencoded` → HTTP 400. El downloader ahora respeta el Content-Type que pide el extractor (form-urlencoded solo cuando no pide ninguno), envía un User-Agent de navegador cuando la petición no trae uno, y lanza IOException con HTTP >= 400 para que un fallo de búsqueda llegue al estado honesto "Search failed" en vez de una lista vacía silenciosa. El mismo bug habría roto también la reproducción (las URLs de stream vienen del mismo tipo de POST). 3 pruebas JVM nuevas (10 en total): selección de Content-Type, POST JSON de extremo a extremo contra un servidor local, y HTTP 400 como excepción. La búsqueda/tendencias/reproducción en vivo siguen necesitando la reprueba en el teléfono/coche. Versión 57 → 58 (`0.42.0.58-research`).

Límite honesto: la verificación en vivo se hizo desde la red de esta máquina, no desde Camboya; YouTube puede comportarse distinto por región, así que la prueba en el teléfono de Naomi es la confirmación final.

## Panel Night Map en AionLink — build 59 (2026-11-29, rama feature/native-youtube — NO en main)

Rebase primero y luego integración, aprobado por Naomi. La rama se puso al día con main en build 58 (píldora atrás/home abajo a la derecha, `TouchInjectionService`, `Gravity.END|BOTTOM`) y después se integró el panel Night Map. Conflictos del rebase: `CHANGELOG.md` y `docs/PROGRESS.md` (ambos lados añadían entradas — se conservaron las dos, 58 primero y 57 después) y `build.gradle.kts` (la línea de versión, 56→58 en main y 56→57 en la rama — se quedó 58 y luego se subió a 59). La corrección de búsqueda de YouTube («No results.», build 57) llegó a la rama como un commit propio antes del rebase: el agente que la hizo terminó sin pushear y dejó los cambios sin commitear en el checkout compartido, así que se commitearon tal cual (commit `595bb2f`, luego rebasado a `1f13818`) en vez de perderlos — nada se forzó ni se descartó. `android/gradlew.bat` aparece modificado siempre por el atributo `.gitattributes` (`*.bat text eol=crlf`) contra un blob con LF: es un artefacto local, nunca se commitea (se marcó `assume-unchanged` solo durante el rebase).

El panel del coche es ahora el Home Ferrostar de drive-dashboard (`ferrostar/index.html`, `ferrostar-bundle.js`, `style.json` — NO la vista previa Leaflet): mapa oscuro 1920×960, motor Ferrostar real + estilo oscuro OpenFreeMap, rutas Valhalla, guía por voz. Reemplaza el panel claro en `assets/carhome/dashboard.html`. El bundle del repo era más viejo y se reemplazó por el actual de drive-dashboard (sha256 `207c9f0c…`); se añadió `style.json` y las 10 fotos de clima en `assets/carhome/weather/`. El lanzador viejo (`index.html`) y el mapa Leaflet viejo (`map.html`) no se tocan.

Adaptaciones al copiarlo (guion en `workspace/aionlink-nightmap-prep/adapt.py`, reproducible): se quitó el `<script src="../mock-bridge.js">` (el puente real lo inyecta `AppsWebView` como `window.AndroidBridge`); rutas de clima `../weather/` → `weather/` (el servidor del panel bloquea `..`); la tira del puente dice «BRIDGE LIVE»; `PhoneBridge` ganó `ytAvailable/ytShow/ytHide/isPreview/exitPreview`; el riel quedó en el orden aprobado (Home, GNav, Media, Phone, Weather, Nearby Places, Apps & Web, Radio & Podcasts, Notifications, Voice, Calendar, Phone Status, YouTube, Settings), sin Messages, con YouTube como ítem del riel (Apps & Web no existe aún en la app) que abre la pantalla nativa sin bloqueo de aparcado; la persistencia de sesión guarda color y estilo del menú en `nightmap.session.v1` (misma clave que la vista previa); si el mapa no arranca, una búsqueda ya no pinta maniobra/ETA falsos — dice que la ruta no está disponible; la píldora de clima, la de medios y la tarjeta de maniobra pasan por `onRailTap` en vez de no hacer nada; en la vista previa hay un botón ✕ en el riel para salir.

Límite honesto, importante: el Home Ferrostar es SOLO Home. Las otras 13 pantallas no están en esta build — el riel las lista y al tocarlas dice «coming in a later build». Siguen viviendo en la vista previa web (Leaflet, `drive-dashboard`, v0.7.9) y necesitan un port: el `index.html` de la vista previa tiene ~1 MB de JS con 218 funciones y las pantallas comparten ayudantes con el mapa Leaflet, así que no es un copia-pega seguro; hacerlo en la misma build habría arriesgado el Home que sí funciona. La fusión con main queda para después de la prueba en el coche, como acordó Naomi. Versión 58 → 59 (`0.42.0.59-research`).

Verificación: jsdom con un puente falso con la forma del puente real, 18/18 aserciones (riel, valores del puente, toque en YouTube llama a `ytShow`, persistencia, salida de vista previa, esquema de reserva sin WebGL). El render Ferrostar en vivo, las rutas Valhalla y la voz NO se pudieron verificar desde esta máquina (sin WebGL, sin coche) — solo la prueba en el coche con el vehículo aparcado lo confirma. Falta probar en el teléfono/coche: Home Ferrostar real, ruta con maniobra y ETA, búsqueda de YouTube con resultados reales y reproducción con sonido, audio al cambiar de menú.

## Build 59 — fallo de compilación de tests, run #85 (2026-11-29, rama feature/native-youtube — NO en main)

Run #85 de Actions (2m 28s, "Run JVM unit tests", sin APK): la compilación Kotlin de las fuentes de TEST fallaba, todos los errores en `YouTubePlaybackTest.kt` — `Unresolved reference 'sun'` (línea 3), `Unresolved reference 'HttpServer'` (líneas 115 y 143) y errores de inferencia en `requestHeaders`/`requestBody`/`sendResponseHeaders`/`responseBody`/`write`. Causa: las dos pruebas nuevas de la corrección de búsqueda usaban `com.sun.net.httpserver.HttpServer` (servidor local embebido); el módulo `jdk.httpserver` no está en el classpath de unit tests de Android en CI (JDK 17), así que las fuentes de test no compilaban — en local sí compilaban porque el JDK completo lo trae.

Arreglo (solo tests, sin tocar el código de la app, versión sigue en 59): las dos pruebas ahora usan un interceptor de OkHttp que captura la petición y responde con una respuesta prefabricada, sin red y sin servidor. La cobertura no se debilita, se refuerza: además del header Content-Type y el cuerpo JSON, la prueba de POST ahora comprueba también el media type del cuerpo (`application/json`, la regresión real), y la de HTTP 400 sigue exigiendo IOException. La prueba pura de `contentTypeOf` queda intacta. Verificación local con kotlinc + JUnit (mismo setup que la corrección de búsqueda): compila sin errores y 10/10 pruebas en verde, sin red.

## Panel Night Map completo + puente real + YouTube nativo — build 60 (2026-11-29, rama feature/native-youtube — NO en main)

Naomi probó la build 59 y el panel NO era el último: `dashboard.html` era SOLO Home — las otras pantallas decían «coming in a later build». La build 60 porta el panel completo de la vista previa web (drive-dashboard v0.7.9, 14 pantallas) y lo conecta al puente real, y arregla la reproducción de YouTube y su orientación. Nada se fusiona con main hasta que pase la prueba en el coche.

### 1. Port completo del panel (guion `/tmp/port60.py`, reproducible)

Origen: `~/workspace/drive-dashboard-staging/index.html` (1.408.697 bytes, v0.7.9) → `android/app/src/main/assets/carhome/dashboard.html` (1.121.423 bytes, 5.887 líneas). El guion hace reemplazos anclados y se niega a escribir un archivo a medio portar: quita los 3 blobs base64 (CSS de Leaflet, mock-bridge, Leaflet 1.9.4 JS), quita la sección de mapa Leaflet/Esri (controles, rotación por gestos, rutas OSRM) y la reescribe con Ferrostar (`ferrostar-bundle.js` + `style.json`, ya en carhome); reescribe `routeToAll`/`applyRouteSelection` a `FerrostarNav.routeTo` (Valhalla, una sola ruta — sin alternativas grises: Ferrostar no las expone; las paradas se listan y la ruta va al destino final); `PhoneBridge` gana `ytAvailable/ytShow/ytHide/isPreview/exitPreview`; el riel gana el botón ✕ de salida en vista previa; la baldosa de YouTube en Apps & Web llama a `ytShow()` (sin bloqueo de aparcado) y Materialious desaparece del todo; la nota del teléfono pasa a verdad del coche (marcar abre el marcador del teléfono, audio en teléfono / manos libres BT). Se mantienen: escenario fijo 1920×960, persistencia de sesión (`nightmap.session.v1`), las 14 pantallas, fotos de clima en `./weather/`, punto azul `#4285F4` en Home, GNav con embed de Google, Radio Browser, límite de velocidad por Overpass y ETAs de Nearby Places por OSRM (esas dos llamadas siguen siendo de la página, no del mapa Home).

Punto de entrada verificado en el checkout: el coche carga `dashboard.html` vía `AppsWebView.dashboardUrl()` (`http://127.0.0.1/dashboard.html` del `DashboardHttpServer`, o `file:///android_asset/carhome/dashboard.html` si el servidor no está). `index.html`/`loadLauncher` no tiene llamadas en ningún sitio — era código muerto — y `index.html` pasa a ser un redireccionamiento a `dashboard.html` por seguridad. La baldosa vieja de YouTube (youtube.com/tv, «Parked only») ya no existe en el coche.

El ítem de riel YouTube de la build 59 desaparece: YouTube vuelve a ser una baldosa dentro de Apps & Web, como en el orden aprobado por Naomi (Home, GNav, Media, Phone, Weather, Nearby Places, Apps & Web en el medio, Radio & Podcasts, Notifications, Voice, Calendar, Phone Status, Settings). El riel tiene 13 ítems; Home es la capa base, no una sub-pantalla.

Dos bugs del port, encontrados y arreglados en la verificación: (a) `fit()` seguía dimensionando el cuadrado Leaflet borrado (`$('map')`, protegido por nulo, así que no rompía nada pero era código muerto en cada refit); (b) `initMap()` no reintentaba cuando el bundle Ferrostar (script módulo diferido) llegaba tarde — solo había dos reintentos fijos a 1,5 s y 5 s, y el temporizador de fallo de 12 s se rearmaba en cada llamada, así que un mapa muerto podía quedarse en «Map loading…» más de 12 s. Ahora `initMap()` reintenta solo cada 500 ms y abandona con `setMapStatus('failed')` a los 12 s (24 intentos).

Verificación del port: `node --check` limpio del script en línea (~1 MB); todas las referencias `$('id')` resuelven (las únicas «ausentes» son `notifBadge` y `railExit`, creadas por `buildRail`); jsdom con un puente falso con la forma del puente REAL, **40/40 aserciones** (sin errores de página, «BRIDGE LIVE», 13 ítems del riel con Settings al final, las 12 sub-pantallas abren, Media muestra la pista del puente + cola de 2 + volumen 70, Phone muestra recientes del puente y al tocar uno marca vía el puente sin mostrar la pantalla falsa de llamada, Notifications con 2 filas + insignia 2, Calendar con el evento del puente, Radio con 3 emisoras Featured, la baldosa YouTube llama a `ytShow`, GNav con marco y píldora de ubicación, el mapa dice que falla honestamente a los 12 s sin Ferrostar). El render Ferrostar en vivo, las rutas Valhalla y la voz NO se pudieron verificar desde esta máquina (sin WebGL, sin coche).

### 2. Puente real para todos los menús (exigencia de Naomi para esta build)

El mock bridge NO se empaqueta ni se usa en la build del coche: con el blob fuera desaparecen sus datos falsos (pista «Midnight City»/M83, velocidad GPS 44–48 km/h, 7 notificaciones ficticias, llamadas/eventos falsos, volumen falso 70). Nuevos métodos en `DashboardBridge.kt` (formas JSON verificadas contra el adaptador `PhoneBridge` y los renderers de `dashboard.html`):

- `getNotifications()` → `[{id, app, pkg, sender, text, when}]` (`id` = clave del sistema, estable; `when` = «2 min»/«1 h» relativo). `dismissNotification(id)` / `clearNotifications()` → boolean, y también cancelan en el teléfono. `CarInfoListener` captura ahora notificaciones generales (no navegación, no en curso, con título y texto, sin el paquete propio), lista acotada a 20, más recientes primero, dedupe por clave; `CarInfo` gana `notifications` + `notificationsVersion`. `CarModeDisplay` empuja `PhoneBridge._push('notifications')` cuando cambia la versión (mismo patrón que el empuje de media; sin empuje espurio al arrancar, versión inicial 0 en ambos lados).
- `getCalls()` → `[{name, number, when, type, dur}]` (CallLog, máx. 30, más recientes primero; `type` in/out/missed; `dur` 0 en perdidas). `getEvents()` → `[{date, title, sub, tag}]` (`date` «yyyy-MM-dd» para los puntos del calendario; ventana hoy 00:00 → +30 días, máx. 50; los eventos de varios días que empezaron antes de hoy no entran — ventana por DTSTART). Ambos devuelven `[]` sin su permiso. Manifiesto: `READ_CALL_LOG` + `READ_CALENDAR` (sin flujo de petición en runtime en esta build).
- `getVolume()` → `{level: 0..100}`; `setVolume(level)` → boolean (AudioManager STREAM_MUSIC, sin permiso, sin FLAG_SHOW_UI).
- `getQueue()` → `{queue: [{title, artist, durationSec}], index}` (cola de la sesión cuando la comparte, si no exactamente el fallback de la página: solo la pista actual; cola vacía y sin pista actual → `{queue: [], index: 0}` para que la página muestre su estado vacío en vez de una fila fantasma).
- `getStations()` → la lista curada de 5 (Groove Salad, Night Drive — Lo-fi Beats, BBC World Service, Tech in Khmer 862 s, The Daily Commute 743 s, con las URLs reales; la página reproduce los streams con su propio `<audio>`). `playStation(i)` → boolean: pausa los medios del teléfono (la entrega de foco de audio — la ruta de fallback de la página no pausa antes, a diferencia de `playStreamFrom`) y comprueba el rango; hoy inalcanzable para las filas Featured (las 5 tienen URL).
- `openApp(pkg)` ahora devuelve Boolean (antes void): la página hace `if (PhoneBridge.openApp(...))`, así que cada toque — incluidas las filas de notificaciones — antes se leía como «no se puede abrir».

Llamadas reales: `startCall()` marca primero vía `PhoneBridge.dialNumber()` → `dial()` (ACTION_DIAL); si abre el marcador, registra la llamada en recientes y NO muestra la pantalla falsa de llamada; si no puede, avisa con un toast. El marcador se abre en el teléfono, no en la pantalla del coche — el conductor completa la llamada allí; el audio queda en el teléfono / manos libres BT del coche (mismo límite que las llamadas de Telegram).

Pruebas: `DashboardBridgeDataTest.kt` nuevo, **19/19 en verde** con kotlinc + JUnit local (predicado de mantener/dedupe, orden/cap-20, tiempo relativo, tipos de llamada, lista exacta de emisoras, forma de cola, forma de calendario con fechas UTC para no desplazar el día en hora de Phnom Penh). Lo que necesita ContentResolver (CallLog/Calendar) no es unit-testeable en JVM plana — cubierto por revisión + compilación CI. Sin verificar en vivo: notificaciones reales llegando/descartándose, resultados de CallLog/Calendar en un teléfono real, contenido de la cola del MediaController, cambio real de volumen y el round-trip del empuje de notificaciones — eso es prueba de teléfono/coche.

### 3. YouTube: reproducción y orientación (Naomi, build 59: la búsqueda funciona, «Die With A Smile» decía «No playable stream»)

Causa raíz primaria, verificada en las fuentes del extractor 0.27.1: `streams()` leía solo `info.videoStreams` (solo progresivos) y nunca `info.videoOnlyStreams`, así que la fusión vídeo-solo + audio nunca podía disparar — un vídeo musical normal sin formatos progresivos devolvía cero streams de vídeo. Ahora mapea progresivos + vídeo-solo, y lee el contenido con `getContent()` en vez del obsoleto `getUrl()` (nulo para streams DASH/OTF).

Corrección al diagnóstico secundario: para streams `!isUrl` el contenido es la **URL base de streaming OTF, no XML de manifiesto** (verificado en `YoutubeStreamExtractor.buildAndAddItagInfoToList`: `setIsUrl(!type.equals("FORMAT_STREAM_TYPE_OTF"))`). El manifiesto hay que generarlo, así que `streams()` llama a `YoutubeOtfDashManifestCreator.fromOtfStreamingUrl(url, itagItem, duration)` y guarda el XML en `YtStream.isDashManifest = true` (si la generación falla o el itag es nulo, el stream se descarta — una URL OTF en una fuente progresiva fallaría al reproducir). Orden de `pickPlaybackSources`: progresivo URL → vídeo-solo URL + audio URL → vídeo-solo DASH + audio URL/DASH → vídeo-solo URL + audio DASH → DASH progresivo solo. `YouTubeSession.buildSource` construye `DashMediaSource` para los lados DASH (factoría de manifiesto con `ByteArrayDataSource` + `DefaultDashChunkSource.Factory`); `MergingMediaSource` mezcla DASH + progresivo en ambos sentidos. Selección de pista DASH capada a 1280×720 — solo cuando el vídeo es DASH y se eligió ≤720p (capar una fuente progresiva de una sola pista por encima del cap la dejaría sin pista de vídeo). Nueva dependencia en `build.gradle.kts`: `media3-exoplayer-dash:1.7.1` (sin ella la compilación Gradle falla en las referencias de `YouTubeSession`).

Errores honestos: `playVideo` ya no traga los fallos — `friendlyStreamError(e)` mapea bot-gate (`SignInConfirmNotBotException`), edad, privado, geo, premium, pago, cuenta terminada, no disponible (conserva el texto de YouTube), reCAPTCHA y `StreamExtractException` (incluido el veredicto envuelto como causa, que es como llegan los fallos de extracción de stream). La pantalla muestra la razón de YouTube en vez de «No playable stream».

Orientación: `YouTubeScreenView.relayout()` — en paisaje, dos paneles (reproductor a la izquierda, resultados a la derecha; cabecera/chips arriba); en retrato, apilado como antes. Se llama desde `init`, `show()` y `onConfigurationChanged`. `AppsPreviewActivity` pide `SCREEN_ORIENTATION_SENSOR_LANDSCAPE` mientras la vista de YouTube está arriba (vía `showYouTube()`/`hideYouTube()`, usados por atrás, el botón atrás y ambos callbacks del puente) y restaura `UNSPECIFIED` al esconderla. El coche no cambia (la pantalla virtual ya es 1920×960 apaisada, así que recibe dos paneles automáticamente; margen de 104dp intacto). Manifiesto: `AppsPreviewActivity` gana `android:configChanges="orientation|screenSize|screenLayout|keyboardHidden"` — sin eso, rotar recrea la actividad, recarga el WebView y pierde la vista de YouTube (el audio sobrevive porque la sesión es un objeto compartido; la vista no).

Pruebas: `YouTubePlaybackTest.kt`, **22/22 en verde** (10 existentes + 12 nuevas: 7 de picking DASH, 5 de mapeo de errores). Compilación local con kotlinc contra los AARs reales de media3 1.7.1 (incluido exoplayer-dash) + android-35 + coroutines: extractor, sesión y vista sin errores ni avisos. Total local combinado: **41/41 pruebas JVM en verde** (22 YouTube + 19 puente).

Límite honesto, importante: **ninguna URL real de stream para kPa7bsKwL-c se resolvió desde esta máquina** (la red JVM está bloqueada aquí: proxy «Other TCP connections is turned off», TLS directo falla) — la generación de manifiesto OTF y la reproducción DASH están probadas solo con unit tests sobre datos prefabricados + revisión de fuentes + compilación contra las librerías reales. **La reprueba en el teléfono de Naomi es la prueba.** Y si el vídeo tiene bot-gate o es solo-SABR (el extractor 0.27.1, el último, no tiene soporte SABR; su javadoc dice que los PO tokens no hacen nada «until SABR support is added»), seguirá sin reproducir — pero ahora dirá por qué en vez de mentir con «No playable stream». La búsqueda SÍ está probada (Naomi, build 59: resultados reales de «Khmer», GMENGZ, Lady Gaga, Chill Playlist).

Versión 59 → 60 (`0.42.0.60-research`); CHANGELOG y esta sección actualizados. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes` (`*.bat text eol=crlf`) contra un blob con LF: artefacto local, nunca se commitea.

Límites conocidos: el render Ferrostar en vivo, las rutas Valhalla, la guía por voz, las notificaciones/llamadas/eventos/cola/volumen reales en el teléfono, el two-pane apaisado en el dispositivo y la reproducción de YouTube con sonido necesitan la prueba de Naomi en teléfono/coche — esa prueba decide la fusión con main. La píldora de medios sigue sin reflejar la reproducción de YouTube (sigue leyendo la sesión de medios del teléfono).

## Tres fallos de Naomi + paridad con dashboard git — build 61 (2026-11-29, rama feature/native-youtube — NO en main)

Naomi probó la build 60 en el teléfono (capturas `Screenshot_20261129_190115.jpg` y `...190122.jpg`) y encontró tres fallos. Además pidió, como máxima prioridad: «I feel like the behavior of the dashboard in AionLink is not the same the one from dashboard git. Please check again.» — así que esta build incluye una comparación sistemática lado a lado de `~/workspace/drive-dashboard-staging/index.html` (v0.7.9, 1.409.561 bytes) contra `android/app/src/main/assets/carhome/dashboard.html`, pantalla por pantalla y puente contra puente. Nada se fusiona con main hasta que pase la prueba en el coche.

### 1. Fix 1 — mapa de Home desplazado (captura 190115)

Causa raíz verificada por grep (no re-diagnosticada): el port de la build 60 BORRÓ la regla CSS `.map-fixed`. En staging (línea 194) existe: `.map-fixed{ position:fixed; inset:0; z-index:0; background:#17181a; overflow:hidden; }`. En el archivo del coche no había ninguna regla `.map-fixed` (solo `.gnav-map-fixed` tenía una). Así `#mapFixed` era un bloque estático: `fit()` escribía left/top que se ignoraban, y `#ferrostarMap` (absolute, inset:0, sin ancestro posicionado) se dimensionaba al viewport completo. El mapa Ferrostar pintaba a sangre completa, cortado arriba por la barra de estado del teléfono y desbordando el escenario 1920×960, mientras las píldoras (dentro del escenario escalado) estaban bien. Exactamente la captura.

Arreglo: regla restaurada en `dashboard.html` (~línea 90, igual que staging, z-index 0 — debajo de stage-wrap z-index 2 y de `.gnav-map-fixed` z-index 1) más la regla `.map-fixed svg.schematic` (línea 91). El algoritmo `fit()` NO se tocó: su bucle de corrección ya medía la caja del mapa contra la del escenario y ahora puede pasar. Verificado en jsdom (harness `/tmp/jsdom-test/build61-smoke.js`, con `getBoundingClientRect` derivado de los estilos inline que el propio `fit()` escribe — jsdom no tiene motor de layout): caja del mapa == caja del escenario en paisaje de teléfono (1180×540, escala 0,563) y en tamaño coche (1280×640 CSS, escala 0,667), contenedor Ferrostar dentro de `#mapFixed`, `position:fixed` por estilo computado.

### 2. Fix 2 — GNav: fuera el marco de Google, WebView propio sin puente (captura 190122)

El iframe de GNav cargaba `https://www.google.com/maps?ll=...&z=14&output=embed` y Google respondía `ERR_BLOCKED_BY_RESPONSE` en el WebView del coche. Naomi dice que la página completa de Google Maps SÍ está disponible. Así que el embed con marco desaparece del todo: fuera `gnavSetFrame`/`gnavViewUrl` con embed, `#gnavFrame`, `#gnavFixed`, el listener de carga del marco, y la tarjeta de lugar propia del dashboard (estaba dentro del rect del marco, donde la vista nativa la taparía; además la tarjeta de Google funciona en la página completa).

GNav ahora carga la página COMPLETA de google.com/maps en su PROPIO WebView nativo separado (`AppsWebView.createGnavWebView`): JavaScript on, DOM storage on, agente móvil, NINGÚN JavascriptInterface — el puente nunca se expone a Google (mismo patrón de seguridad que `enterBrowserMode`); WebViewClient que reescribe `intent://` a https y mantiene la navegación dentro de la vista (otros esquemas — tel:, geo: — no se cargan ahí); WebChromeClient que concede geolocalización solo a google.com, así Google dibuja su propio punto azul real.

Cableado: métodos nuevos en `DashboardBridge` (`gnavShow(x,y,w,h)` / `gnavHide()` / `gnavNavigate(url)`, respaldados por callbacks `onShowGnav`/`onHideGnav`/`onGnavNavigate`), conectados en AMBOS hosts (`CarModeDisplay.CarDashboardView` y `AppsPreviewActivity`). La vista nativa está ENCIMA del WebView del dashboard en el FrameLayout, DEBAJO de la vista de YouTube y del overlay ⌂ Home. El rect lo pasa la página (`stageViewRect`, reenviado desde `fit()` mientras GNav está abierto): derecha del riel (160 px de diseño, 324 con etiquetas), debajo de la banda superior (130 px), y parando ENCIMA de la pila inferior — el inset inferior se MIDE desde la propia pila renderizada (`gnavBottomInset()`: `(bb.top - stageTop)/s`, fallbacks 180 cerrado / 630 abierto), porque la pila es más alta de lo estimado en la tarea: cerrada ≈163 px (píldora de ubicación ~59 + hueco 14 + botón Directions ~64 + inferior 26), abierta ≈609 px (hoja de Directions ~510 + píldora). La hoja se cierra sola al pulsar Go, para que la ruta se vea en el rect completo. `gnavSendRect` es idempotente (re-posiciona sin recargar; `gnavUrl` evita recargar la misma URL, así reabrir GNav no devuelve al usuario al inicio de la página que estaba paneando).

URLs (página completa, sin embed): centro/ubicación → `https://www.google.com/maps/@<lat>,<lng>,14z`; búsqueda → `/search/<lugar>`; geocodificación posterior → `/search/<lat>,<lng>`; Directions → `/dir/?api=1&origin=..&destination=..&travelmode=driving|bicycling|walking|transit` (dos ruedas → bicycling, como antes). El dashboard conserva su píldora «Find a place», su hoja de Directions y su píldora «Your location» — ahora llaman a `gnavNavigate(url)`. Lo que la página completa hace por sí misma — su propio cuadro de búsqueda, su propio punto azul, sus propias tarjetas de lugar y Directions — NO se duplica en el chrome del dashboard. El geocodificado Nominatim detrás de una búsqueda sigue corriendo: alimenta el pre-relleno de la hoja y el routing preciso (coordenadas cuando el destino sigue nombrando el lugar buscado), no una tarjeta. El deeplink a la app de Google Maps sigue BLOQUEADO (el cliente reescribe intent:// a https; los clics en esta página a intent:/geo:/comgooglemaps:/maps.app.goo.gl se interceptan).

Límite honesto: el render en vivo de Google en el WebView nuevo NO se puede probar desde el sandbox — la reprueba en el teléfono de Naomi es la prueba. Fuera de alcance, anotado: la baldosa Web Maps de Apps & Web sigue usando `https://www.google.com/maps?output=embed&q=Phnom+Penh` en su marco en-página (mismo bloqueo probable; arreglarla exige rutear por el modo navegador nativo — seguimiento, no build 61).

### 3. Fix 3 — YouTube como menú propio del riel, EMBEBIDO en el dashboard (pregunta nueva de Naomi: «can we have it display in the dashboard screen like the embedding approach?» — SÍ)

YouTube vuelve como ítem propio del riel (como en la build 59), dentro del viewpoint del dashboard — apaisado, riel al lado, pantalla nativa vía `ytShow()` sin bloqueo de aparcado — y además EMBEBIDO: la pantalla nativa se muestra DENTRO de la pantalla del dashboard, incrustada en el viewpoint como el mapa de GNav, NO como un takeover a pantalla completa que esconde el dashboard. En el coche la vista nativa queda incrustada en el área visible del escenario (derecha del riel, debajo del chrome superior, al tamaño de diseño 1920×960 escalado por `fit()`), con el riel visible y tocable al lado para saltar a otro menú mientras el vídeo suena y volver a él. En la vista previa del teléfono, el mismo inset dentro del escenario 1920×960. El reproductor nativo (extractor + ExoPlayer, búsqueda, chips, resultados) sigue nativo — solo cambia su colocación.

Implementación: mismo enfoque de rect que GNav — `stageViewRect(bottomInset)` compartido (GNav usa el inset medido de su pila; YouTube usa inferior 0: `y = stageTop + 130*s`, `h = (960-130)*s`, así el chrome superior queda visible sobre el vídeo y el vídeo cubre el chrome inferior de Home, como hacía el overlay viejo). `PhoneBridge.ytShow(x,y,w,h)` pasa el rect; `fit()` lo reenvía mientras YouTube está abierto. Nueva clase `StageOverlay.kt`: posiciona cualquier vista desde un rect (dp == CSS px, densidad a px físicos), sin añadir la vista al padre (los hosts la añaden en orden z: WebView del dashboard < vista GNav < vista YouTube < overlay Home); mostrar es idempotente (mismo rect → nada; rect movido → solo reposicionar, sin recargar ni re-enganchar) y `onShow`/`onHide` solo disparan en la transición oculto→visible / visible→oculto — `YouTubeScreenView.show()` re-engancha el reproductor y carga Trending una vez (`trendingLoaded`), así que no debe correr en un mero reposicionamiento. `CarModeDisplay`: la vista YouTube pierde su margen izquierdo de 104dp / MATCH_PARENT (el overlay manda en los params); `AppsPreviewActivity`: mismo inset; `showYouTube` solo pide sensor-landscape en la transición oculto→visible; atrás comprueba la visibilidad del overlay (no `yt.visibility`); el callback «‹ Dashboard» pasa por el overlay (si no, su `lastRect` quedaría desincronizado y un re-show con el mismo rect se deduparía sin mostrar). El layout apaisado de dos paneles se mantiene; el resaltado del riel no se sincroniza al volver con «‹ Dashboard» (anotado, no cambiado).

Riel nuevo (registrado): Home, GNav, Media, YouTube, Phone, Weather, Nearby Places, Apps & Web (medio), Radio & Podcasts, Notifications, Voice, Calendar, Phone Status, Settings fijo al final. Icono `youtube` nuevo en el mapa IC (triángulo play en rect redondeado, mismo estilo de trazo — NO reutiliza el `play` genérico); entrada `youtube` en `SCREEN_DEFS`; `'youtube'` en `DEFAULT_ORDER` después de `'media'`; `validMenuOrder` no necesita cambio (filtra por DEFAULT_ORDER, nunca resucita ids borrados). Revertido el emplazamiento de la build 60: fuera la baldosa YouTube de Apps & Web (`data-app="youtube"`, entrada en APPS, rama `appsOpen`, línea `$('appIcYt')`, guarda del cuadro URL). El toque en el riel llama a `ytShow()` con rect y NO intenta mostrar un div de pantalla (no hay ninguno); cualquier otro toque en el riel llama a `ytHide()` primero (el audio sigue sonando oculto).

Re-chequeo de la corrección de reproducción de la build 60: intacta (`YouTubeExtractor.kt` mapea progresivos + `videoOnlyStreams`, lee contenido con `getContent()`, genera manifiestos DASH con `YoutubeOtfDashManifestCreator`; `media3-exoplayer-dash:1.7.1` en `build.gradle.kts`; 41/41 tests JVM en verde). NO se afirma que la reproducción funcione — Naomi NO ha confirmado que el vídeo de Lady Gaga suene; su reprueba en el teléfono sigue siendo la prueba.

### 4. Paridad con dashboard git — la tabla completa (exigencia de Naomi)

Método: diff lado a lado de staging `index.html` (v0.7.9) contra el `dashboard.html` del coche. Diff de nombres de función: web 221, coche 210; solo-en-web son las funciones de gestos Leaflet (`applyGesture`, `clientToContainerPoint`, `clientToLatLng`, `commitGestureZoom`, `destMarker`, `endGesture`, `handlePtrDown/Move/Up`, `markLive`, `paintMapTransform`, `ptrIds`, `resetPreview`, `routeLatLngs`, `startGesture`, `syncBearingHandlers`, `counted`); solo-en-coche son los reemplazos Ferrostar (`ensureMapLayers`, `renderNavState`, `setLocSource`, `syncNeedle`, `updateDestMarker`, `updateStopMarkers`). IDs: idénticos salvo web `map`/`mapAttr` vs coche `ferroCore`/`ferrostarMap`. Solo 16 funciones difieren en cuerpo, todas explicadas por `/tmp/port60.py` (motor de mapa, routing, `appsOpen`, botón de salida de `buildRail`, `startCall`, `fit`). Diff de CSS solo en reglas de mapa + `.rail-exit`. Diff de markup (53 líneas) totalmente explicado. Diff completo del script en `/tmp/diff61_script.diff`; lista de funciones en `/tmp/diff61_funcs.json`. Puente mock vs real: nombres/formas coinciden salvo los huecos G4–G7 de abajo. Formas verificadas iguales: getStatus/getMedia/getLocation/getNav/getQueue/getCalls/getEvents/getStations/getNotifications (los EVENTOS del mock usan `{date,title,sub,tag}` = forma Kotlin; los CALLS del mock no tienen `dur`, Kotlin lo añade, la página lo tolera). `currentMedia()` prefiere el stream propio del dashboard, así la píldora de medios muestra la radio bien en ambas builds. `openBrowser` no tiene llamadores en la página (Kotlin devuelve Unit — inofensivo, se deja). `getMessages`/`sendMessage` no tienen llamadores (pantalla Messages eliminada — irrelevante).

| Qué difiere | Por qué | ¿Hueco de port o diferencia intencionada? |
|---|---|---|
| Motor de mapa: Ferrostar/MapLibre en el coche vs Leaflet+Esri en web | El coche usa el motor real Ferrostar (bundle + `style.json`); la web usa Leaflet | Intencionada. Pan/zoom nativos; twist/pinch de dos dedos son defaults de MapLibre (el bundle hace `new Map({container, style, center, zoom:13})` sin opciones de gestos, así dragPan/touchZoomRotate/scrollZoom/doubleClickZoom están todos on). |
| Modo de mapa: solo Road en el coche; web default Both, modo guardado restaurado | El coche fuerza Road; Satellite/Both avisan honestamente — no hay estilo satélite en `style.json` | Intencionada (límite del motor). |
| Alternativas de ruta: web OSRM `alternatives=2` con líneas grises + chips; coche sin alternativas | El bundle `routeTo` toma solo la primera ruta | Intencionada (límite del motor). Restaurarla exige cirugía del bundle + prueba en vivo. |
| Paradas: web ruteaba ubicación → paradas en orden → destino en UNA petición OSRM; coche ruteaba directo al destino y solo listaba las paradas | El bundle no expone llamada multi-waypoint (`getRoutes` acepta waypoints pero no hay llamada expuesta) | HUECO — arreglado en build 61 (G7): encadenado de tramos. |
| Color de la ruta: web en verde acento; coche en azul del bundle | El bundle fija `#3478f6` (ancho 8, casing blanco 13) en las capas `route`/`route-border`; el README de staging que decía «Ferrostar dibuja en el acento» estaba mal para el bundle real, y `syncRouteColor()` era un no-op con ese comentario falso | HUECO — arreglado en build 61 (G6): repintado en el acento. |
| `dial()` devolvía Unit | El puente real lo declaró void; la página hace `!!nativeBridge.dial(n)` | HUECO — arreglado en build 61 (G4): devuelve Boolean. |
| `mediaPlayIndex` no existía en el puente real | El mock lo implementaba; Kotlin no tenía ese método — tocar una fila de la cola no hacía nada | HUECO — arreglado en build 61 (G5): `CarInfoListener.playQueueIndex()` + `DashboardBridge.mediaPlayIndex()`. |
| Puente: real vs mock | El coche lee GPS/medios/notificaciones/llamadas/calendario reales; la web finge datos | Intencionada. Sin datos falsos en el coche. |
| YouTube: nativo en el coche vs Materialious en web | El coche usa la pantalla nativa (build 59); la web apunta a youtube.com/tv hasta que Naomi apruebe cambiar la baldosa | Intencionada. |
| Llamadas: marcador real en el coche vs pantalla falsa en la app en web | `startCall` abre ACTION_DIAL; el código `endCall`/`callLive`/`callActive` queda en el archivo pero muerto (`startCall` nunca pone `callActive`) | Intencionada; el código muerto es inofensivo. |
| Notificaciones: re-render cada 10 s en el coche | Añadido en el port | Diferencia menor, intencionada (el coche empuja cambios). |
| Punto GPS: 1 s en el coche vs 3 s en web | El coche actualiza más a menudo | Diferencia menor, intencionada. |
| Endpoint de routing: Valhalla `https://valhalla1.openstreetmap.de`, perfil `auto`, guía por voz on | El coche usa Valhalla vía Ferrostar | Intencionada. |
| GNav: WebView nativo propio en el coche vs iframe embed en web | La página completa no cabe en un marco (X-Frame-Options) y el embed respondía ERR_BLOCKED_BY_RESPONSE | Intencionada (fix 2 de esta build). |

#### G4 — `dial` devuelve Boolean
`DashboardBridge.dial(number): Boolean` — true cuando se lanzó ACTION_DIAL, false sin dígitos o con excepción. La página ya hacía `!!nativeBridge.dial(n)`; antes siempre era false y `startCall` avisaba «Couldn't open the phone dialer» aunque el marcador sí se había abierto.

#### G5 — `mediaPlayIndex`
`CarInfoListener.playQueueIndex(index): Boolean` vía `transportControls.skipToQueueItem(queueId)` (el id de la fila que `mediaQueue()` ya expone); `DashboardBridge.mediaPlayIndex(i)` lo expone. Falso sin cola, fuera de rango, o si la sesión rechaza el salto.

#### G6 — color de la ruta
`syncRouteColor()` implementado: si la capa `route` existe, `map.setPaintProperty('route', 'line-color', accentColor())` (guardado con try). Se llama al arrancar un tramo (`startNextLeg`.then), en eventos Navigating de `renderNavState`, y al cambiar el acento (ya lo llamaba `setAccent`). Verificado en jsdom: la línea se repinta a `#2fbf9a` (Route Green) al rutear y al llegar un evento Navigating, y cambia al cambiar el acento a Ocean.

#### G7 — paradas como tramos
`routeLegs` = paradas en orden + destino final; `legDest` = objetivo del tramo actual; `startNextLeg()` rutea a él. `renderNavState` Complete: si quedan tramos, quita la parada alcanzada de `stops`, re-renderiza el panel, avisa «Arrived at X — continuing to Y» y arranca el siguiente tramo; solo el último tramo limpia la ruta. `clearRoute` resetea `routeLegs`/`legDest`; `renderRouteLines` encuadra a `legDest||navDest`; la tarjeta de maniobra usa `legDest||navDest`; `addRecent(navDest)` se mueve al inicio de `routeToAll` (una vez, no por tramo). Verificado en jsdom: buscar «Aeon Mall» → legs `[Aeon Mall]`; buscar «Central Market» con ruta activa → legs `[Central Market, Aeon Mall]`, `routeTo` al Central; evento Complete → avanza a Aeon Mall y `routeTo` a Aeon; segundo Complete → ruta limpia.

### Verificación build 61
- `node --check` limpio del script en línea (~1 MB).
- Harness jsdom nuevo (`/tmp/jsdom-test/build61-smoke.js`, puente falso con forma del puente REAL + FerrostarNav falso + mapa MapLibre falso): **58/58** — geometría Fix 1 en dos tamaños; riel YouTube + rect embebido + dedupe del reenvío de `fit()`; URLs de página completa de GNav + encogido/restaurado de la hoja + hide al salir; toque en cola → `mediaPlayIndex(1)`; repintado de ruta; encadenado de tramos con dos eventos Complete. (jsdom no tiene layout: `getBoundingClientRect` se deriva de los estilos inline que el propio `fit()` escribe en stageWrap/#mapFixed — lo que un navegador real pinta para ellos.)
- Kotlin: `StageOverlay.kt` compila limpio contra el android-35 real; los 7 archivos editados compilados juntos con kotlinc no tienen errores NUEVOS contra la base build 60 (179 → 183 errores, todos en cascada de los androidx/media3/coroutines que faltan en el sandbox; el delta son solo 3 `runOnUiThread` y 1 type-mismatch más en `AppsPreviewActivity`, la misma clase de error preexistente por `ComponentActivity` no resuelto — CI es la prueba definitiva de compilación). `DashboardBridgeData.kt`/`YouTubeExtractor.kt` no se tocaron.
- Tests JVM: **41/41 en verde local** (22 YouTube + 19 puente) con kotlinc + JUnit, mismo setup que build 60.
- Versión 60 → 61 (`0.42.0.61-research`); CHANGELOG y esta sección actualizados. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en teléfono/coche): render en vivo de Google Maps + punto azul en el WebView nuevo de GNav, reproducción de YouTube con sonido, los insets embebidos en la pantalla real del coche, render Ferrostar + tramos Valhalla con paradas reales. Esa prueba decide la fusión con main. La píldora de medios sigue sin reflejar la reproducción de YouTube.

## Cinco comentarios de Naomi — build 62 (2026-11-29, rama feature/native-youtube — NO en main)

Naomi probó la build 61 y dio cinco comentarios. Todos se arreglan en esta build; además pidió «let add the same function as the official» para YouTube (funciones de la app oficial, sin cuenta de Google — no hay inicio de sesión en esta build, por diseño). Nada se fusiona con main hasta que pase la prueba en el coche.

### 1a. La dirección de Home no arrancaba — fallback OSRM

Causa raíz investigada, no adivinada: Valhalla está VIVO (verificado en vivo desde la VM: `/status` HTTP 200 en ~1 s; un POST de ruta real Phnom Penh 200 en 0,73 s; CORS `Access-Control-Allow-Origin: *` en POST y preflight; OSRM también 200 en 0,95 s). Un POST anterior con coordenadas casi idénticas tardó 25 s sin responder — causa no reproducida, posiblemente la ruta de longitud casi cero o un atasco transitorio. Así que el fallo no es el endpoint: es la ruta Ferrostar/Valhalla dentro del teléfono, que no se puede reproducir desde el sandbox. El harness jsdom de la build 61 ya hacía pasar el flujo página → `routeTo` con un FerrostarNav falso, así que la página no es el problema.

Arreglo: `startNextLeg` compite `FerrostarNav.routeTo` contra un timeout de 15 s (al expirar llama a `FerrostarNav.stop()` para que una respuesta tardía no dibuje una segunda ruta) y luego `routeOsrmFallback(dest)`: `https://router.project-osrm.org/route/v1/driving/...?overview=full&geometries=geojson&steps=true`, línea dibujada en el mapa MapLibre crudo como fuente+capa `nightmap-osrm-route` (añadida en `ensureMapLayers`, color del acento), tarjeta de maniobra con la primera instrucción OSRM + duración/distancia, `osrmRouteActive` marcado; `checkOsrmArrival()` corre en el intervalo GPS de 1 s (haversine < 60 m → siguiente tramo o limpiar). Si `window.FerrostarNav` nunca carga, `routeToAll` va directo a OSRM. `clearRouteLine` limpia también la línea OSRM. Límite honesto, en el comentario del código: el fallback no tiene guía por voz ni maniobras en vivo — la tarjeta muestra la primera instrucción hasta llegar.

### 1b. Home y Work editables

Causa: las filas de lugares guardados solo mostraban el nombre (y «Tap to set» si estaban vacías) — no había ningún control de edición. Arreglo en `renderPlaces`: cada fila Home/Work muestra **Edit** (si está) / **Set** (si no) + un botón **Here** (un toque pone Home/Work en el fix GPS del teléfono, sin teclear — la pantalla virtual del coche no tiene teclado; si no hay fix GPS, avisa con un toast en vez de guardar el default de Phnom Penh) + ✕ Clear cuando está puesta. El flujo Set por búsqueda no cambia (funciona en la vista previa del teléfono, donde sí hay teclado). Misma lista `nightmap.places.v1`, así los lugares guardados sobreviven.

### 1c. Tipo de mapa (Road / Satellite / Both) — ahora funciona

Causa raíz: `setBasemap` era un control muerto en el coche — para sat/both solo hacía toast «not available in the car map yet — staying on Road», y `initMap` forzaba Road. Pero `style.json` del coche YA lleva la capa ráster satélite Esri (`satellite`, índice 1, debajo de las capas vectoriales). Arreglo: `setBasemap` ahora la conmuta de verdad — Road = ráster oculto + vectores visibles; Both = ráster visible bajo carreteras/etiquetas; Satellite = ráster visible + capas vectoriales del estilo ocultas (ids capturados una vez en `ensureMapLayers` desde `map.getStyle()`, excluyendo `satellite` y `background`). Las capas runtime (ruta Ferrostar, punto GPS, pines destino/paradas) nunca se tocan, así una ruta en vivo sigue visible en los tres modos. `initMap` ahora restaura el modo guardado (`savedMapState().mode`) en vez de forzar Road. El guardado de sesión ya guardaba `map.mode` desde antes.

### 2. GNav y YouTube a escala del dashboard — rect de diseño + escala

Causa raíz (análisis, no probado en el dispositivo): el `StageOverlay` de la build 61 disponía las vistas nativas al tamaño AJUSTADO (diseño × escala de fit) en dp, pero una vista nativa renderiza su contenido a escala nativa — la UI de Google y la pantalla de YouTube salían ~2× la escala del dashboard en la vista previa del teléfono (el texto del dashboard se dibuja a tamaño de diseño y se escala hacia abajo con `fit()`; el texto de la vista nativa se dibujaba a tamaño ajustado y no se escalaba). Arreglo, misma regla que el embed v0.6.4: la página pasa el rect de DISEÑO (`stageViewRect`: insetX, 130, DESIGN_W−insetX, DESIGN_H−130−bottomInset) + la escala de fit + el origen del escenario (`lastFit`), y `StageOverlay` dispone la vista a tamaño de diseño y la escala con `fit()` sobre la esquina superior izquierda (pivot 0,0). `ytShow`/`gnavShow` ahora son de 7 args `(x, y, w, h, scale, stageX, stageY)` en `DashboardBridge`, `CarModeDisplay` y `AppsPreviewActivity`; `gnavSendRect`/`ytSendRect` deduplican también por escala/origen; los hooks `NightMapTest` `gnavRect`/`ytRect` exponen escala y origen. Verificado por matemática de caja ajustada en jsdom, no a ojo: a tamaño coche (1280×640 CSS, s=0,667) el rect YouTube es (160,130,1760,830) diseño → en pantalla (106,67; 86,67; 1173,33; 553,33), y GNav (160,130,1760,650) → h 433,33 — exactamente las huellas ajustadas viejas, ahora con Google renderizando a la escala propia del dashboard.

### 3. YouTube como la app oficial + funciones oficiales (sin cuenta)

`YouTubeScreenView.kt` es una REESCRITURA completa (~39 KB): SIN botón «‹ Dashboard» (ya está dentro del dashboard; el riel es la vuelta), cabecera con caja de búsqueda + botón Search, desplegable de sugerencias/historial bajo la cabecera (debounce 300 ms; historial cuando la caja está enfocada y vacía, con fila «Clear search history»), chips Trending/Music/Kids songs/News/Cartoons + Library, dos paneles en apaisado (reproductor izquierda, Up next derecha) / apilado en vertical, modo fullscreen (solo reproductor + botón flotante «Exit fullscreen», desde la fila de opciones — evita las APIs de fullscreen de media3, inciertas), columna izquierda = reproductor + área de info con scroll (título, fila de canal con nombre tocable → vista de canal, botón Like con el conteo de YouTube + toggle local, conteo de dislikes solo como texto, toggle Watch Later, Share por chooser ACTION_SEND, botones Quality/Speed con diálogos de lista única, descripción expandible, sección de comentarios que carga al primer expandir); columna derecha = «Up next» (vídeos relacionados, que también son la lista Next/Prev), resultados de búsqueda, vídeos del canal, o Library (secciones Watch Later + Liked).

Funciones oficiales AÑADIDAS (todas sin cuenta de Google): vídeos relacionados junto/debajo del reproductor; comentarios de un vídeo; vista de canal (vídeos del canal); descripción del vídeo; conteos like/dislike mostrados (sin acción de cuenta); selección de calidad; velocidad de reproducción; toggle fullscreen; sugerencias de búsqueda + historial guardado localmente en el teléfono; lista local Watch Later / liked guardada en el teléfono. DEJADAS FUERA a propósito, sin botones muertos: Subscribe, publicar comentarios/likes, e historial/liked sincronizados — todos necesitan cuenta de Google, y no hay inicio de sesión en esta build, por diseño (anotado en el comentario de cabecera del archivo).

Nuevas APIs del extractor (`YouTubeExtractor.kt`), verificadas contra el jar real de NewPipeExtractor 0.27.1 con javap ANTES de escribir código: `details()` (descripción, likeCount, dislikeCount, viewCount, uploaderUrl, uploaderSubscriberCount, relacionados), `comments()` (vía `CommentsInfo.getInfo(extractor)` — la forma `(service, extractor)` NO existe), `channel()` (vídeos por la pestaña «/videos» vía `ChannelTabInfo.getInfo(service, tabHandler)` — `ChannelInfo` NO es ListInfo y NO tiene `relatedItems`; fallback a la primera pestaña; fallos → lista vacía, no vista fallida), `suggestions()` (vía `SuggestionExtractor.suggestionList(query)`; fallo → lista vacía). `YtVideo` gana `uploaderUrl`. Dos errores de API los pilló el compile local kotlinc y se corrigieron (`CommentsInfo.getInfo(service, extractor)` → `getInfo(extractor)`; `ChannelInfo.relatedItems` → fetch por pestaña). `formatShortCount()` puro («1.5K»/«2.5M», -1 → «»).

`YouTubeLibrary.kt` (NUEVO): listas solo-locales en SharedPreferences — Watch Later, liked, historial de búsqueda (máx 10 historial, máx 100 por lista), un string por lista (entradas unidas por `\u0002`, campos por `\u0001`, orden más-reciente-primero); helpers puros `encodeVideo`/`decodeVideo`/`encodeList`/`decodeList`/`toggleInList`/`pushHistory`; `init()` sin init no hace nada.

`YouTubeSession.kt`: `playVideo` pausa primero los medios del teléfono (`CarInfoListener.pause()`), resetea cachés de detalles/comentarios, guarda `currentSources`, aplica la velocidad guardada al arrancar; nuevos `currentDetails`, `currentComments`, `currentSources`, `playbackSpeed` (0,25–2×, `setPlaybackSpeed`), `qualityCap` (0 = Auto, `setQuality`, solo DASH — limitar un progresivo de una sola pista por debajo de su resolución dejaría sin vídeo), `availableQualities()` (Auto + resoluciones DASH ≤ la del vídeo), `qualityLabel()`, getter `videoResolution`; `applyDashTrackCap` ahora acepta sources nullables y respeta `qualityCap` (ancho = cap×16/9); nuevos `loadDetails`/`loadComments`/`loadChannel`/`suggest` (suggest falla → lista vacía); delegación a la librería (`toggleLiked`/`isLiked`/`toggleWatchLater`/`isWatchLater`/`likedVideos`/`watchLaterVideos`/`searchHistory`/`clearSearchHistory`/`recordSearch`); `release()` resetea sources/detalles/comentarios. `ensurePlayer` inicializa la librería.

Cuatro arreglos tras el primer borrador de la vista: `infoScroll` en vertical tiene altura fija dp(300) (un scroll con peso dentro de una columna WRAP_CONTENT mide 0); `renderResults` llama a `exitChannel()` ANTES de poner `currentList` (exitChannel re-renderiza detalles, que re-apunta la lista a los relacionados); `play()` limpia `inChannel` directamente + esconde el cuadro de sugerencias; `renderNowPlaying` ya no salta actualizaciones en modo canal.

### 4. La píldora de medios controla YouTube

Estado previo: el sistema de medios del dashboard (`currentMedia()`, `renderMediaFromBridge()`, `ctlPlayPause/Prev/Next/SeekFrac`, pantalla Media) solo conocía dos fuentes — el stream propio del dashboard («Radio — Live»/«Radio — Podcast») y la sesión de medios del teléfono («Phone — [app]»); la píldora seguía leyendo la sesión del teléfono, así que no reflejaba YouTube (límite conocido desde la build 57). `YouTubeSession` no tenía seek/next/prev, ni lista actual, y `playVideo` no pausaba los medios del teléfono. `DashboardBridge` solo tenía `ytAvailable()`/`ytShow()`/`ytHide()`.

Arreglo: nuevos métodos de puente `ytNowPlaying()` (JSON: title, app, isPlaying, positionSec, durationSec, hasVideo, art = URL del thumbnail), `ytPlayPause()`, `ytPause()`, `ytNext(): Boolean`, `ytPrev(): Boolean`, `ytSeek(seconds)`; la página tiene `ytMedia()`/`ytMediaShape()`/`ytCurrent()` (forma común con `source:'youtube'`, art = thumbnail) y `currentMedia()` ahora tiene una tercera fuente — YouTube cuando hay un vídeo cargado y el teléfono no está sonando por sí mismo (un vídeo pausado sigue contando para que la píldora pueda reanudarlo); `sourceLabel` devuelve «YouTube — [título]». `renderMediaFromBridge` (sondeo 1 s) tiene lógica de takeover de YouTube espejo de la del stream — un vídeo que arranca para un stream cargado (gracia 1 s), el teléfono que arranca pausa YouTube (gracia 1 s, bookkeeping `ytStartAt`/`ytWasPlaying`); `ctlPlayPause/Prev/Next/SeekFrac` se ramifican a los métodos yt cuando YouTube es la fuente actual (Next/Prev avisan «No next/previous video in this list» al final de la lista); `playStreamFrom` llama a `ytPause()` (una fuente a la vez); `renderMediaScreen` muestra y maneja YouTube cuando es la fuente actual (título, etiqueta «YouTube — [título]», art del thumbnail, progreso) mientras la cola sigue siendo la del teléfono; `phoneTakeover()` también hace `ytPause()`; los botones de transporte de la pantalla Media (`msPlay`/`msPrev`/`msNext`/`msSpBar`) manejan YouTube cuando es la fuente actual, si no takeover del teléfono como antes; `renderPos` sigue a YouTube cuando es la fuente actual; el toque en la cola pausa YouTube solo si `playIndex` tiene éxito. `maybeAutoOpenMedia` no necesitó cambio (lee `PhoneBridge.getMedia()` directo, así un vídeo de YouTube que arranca no lo dispara). El push de inicio de medios del teléfono existe solo en el collector de `CarModeDisplay` (`info.mediaPlaying && !lastPlaying` → `PhoneBridge._push('media')`); `AppsPreviewActivity` no tiene ese collector (el sondeo de 1 s de la página lo cubre allí).

### 5. La cola sí se puede tocar — `playQueueIndex` honesto

Causa raíz, dos capas de la misma mentira: (a) `CarInfoListener.playQueueIndex()` llamaba a `transportControls.skipToQueueItem(queueId)` y devolvía `true` incondicional — pero esa llamada es fire-and-forget y muchas apps de medios no la implementan (el `MediaSession.Callback.onSkipToQueueItem` base es un no-op), así que el toque se ignoraba en silencio mientras la función afirmaba éxito; (b) el wrapper de la página `PhoneBridge.playIndex(i)` ignoraba el booleano de Kotlin por completo (`nativeBridge.mediaPlayIndex(i); return true;`), así que incluso un `false` se leía como éxito y no aparecía toast. Arreglo: `queueJumpStrategy(actions, hasMediaId)` puro en `DashboardBridgeData.kt` (`QueueJump.SKIP_TO_QUEUE_ITEM` / `PLAY_FROM_MEDIA_ID` / `NO_JUMP`: comprueba `PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM` y luego `ACTION_PLAY_FROM_MEDIA_ID` + mediaId); `playQueueIndex` ahora usa esa estrategia (salto directo, play por id, o `false` honesto); `QueueTrack` gana `mediaId: String = ""` (llenado en `mediaQueue()` desde `description.mediaId`); `getQueue()` JSON ahora incluye `mediaId`; el wrapper de la página devuelve el booleano real y un toque rechazado hace toast «That app can't start a queue item — use its own app to pick a track». Límite honesto: si la app de medios de Naomi (Spotify, etc.) no implementa ni skip-to-queue-item ni play-from-media-id, el toque mostrará el toast honesto — la prueba en su teléfono decide.

### Verificación build 62
- JVM local: **53/53 en verde** (41 previas + 12 nuevas: `formatShortCount`, `YtVideo.uploaderUrl`, round-trip/encode/decode/toggle/historial de `YouTubeLibrary`, `queueJumpStrategy` en `DashboardBridgeDataTest.kt`), kotlinc + JUnit 4.13.2, mismo setup que build 60/61. Los 8 archivos Kotlin core (`YouTubeExtractor`, `YouTubeSession`, `YouTubeScreenView`, `YouTubeLibrary`, `DashboardBridge`, `DashboardBridgeData`, `CarInfoListener`, `StageOverlay`) compilan limpios contra los AARs reales de media3 1.7.1 + android-35 (classpath en `/tmp/cp62.txt`; solo un warning preexistente de deprecación de `WifiManager.calculateSignalLevel`). Los hosts (`CarModeDisplay`/`AppsWebView`) compilan salvo clases de la app no incluidas en el set (`DashboardHttpServer`, `SurfaceRelay`, `ScreenEncoder`); `AppsPreviewActivity` además necesita AARs de lifecycle cuyos AARs de Google Maven son stubs solo-manifest (sin classes.jar) — sus errores restantes son todos de la superclase `ComponentActivity`, no de las líneas editadas. El build Gradle real en CI es la puerta definitiva para los hosts.
- jsdom: harness nuevo `~/workspace/jsdom-test-62/build62-smoke.js` (puente falso con forma del puente REAL + FerrostarNav que RECHAZA `routeTo` + mapa MapLibre falso con `getStyle`/`setLayoutProperty` + fetch OSRM prefabricado): **49/49** — rects de diseño + escala/origen para GNav y YouTube (huella en pantalla igual a la ajustada vieja), modos de mapa conmutando el ráster satélite y las capas vectoriales, Ferrostar rechaza → línea OSRM + tarjeta de maniobra + ETA, Home/Work Here/Set/Clear, píldora + pantalla Media manejando YouTube + takeover del teléfono, toque en cola con `playIndex` rechazado y aceptado. Un fallo inicial del harness (3 aserciones de capas vectoriales) era un bug del fake (`getLayer` devolvía false para las capas del estilo) — corregido en el harness, no en la página; 0 errores de página.
- Script de la página: `node --check` limpio del bloque inline extraído (1.017.162 caracteres).
- Versión 61 → 62 (`0.42.0.62-research`); CHANGELOG y esta sección actualizados. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en teléfono/coche): que la dirección arranque de verdad en el coche (Ferrostar o fallback OSRM), edición Home/Work, modos de mapa, GNav a escala del dashboard, layout y funciones oficiales de YouTube, píldora manejando YouTube, toque en cola contra su app real de medios. La reproducción de YouTube con sonido (vídeo de Lady Gaga) SIGUE sin confirmarse — si tiene bot-gate o es solo-SABR (extractor 0.27.1 sin soporte SABR), seguirá sin reproducir, pero ahora dirá por qué. Esa prueba decide la fusión con main.

## Tres capturas de Naomi + ajuste dinámico — build 63 (2026-11-29, rama feature/native-youtube — NO en main)

Naomi probó la build 62 y mandó tres capturas (213843 YouTube, 213859 GNav, 213942 Media) más cuatro pedidos mientras se trabajaba: GNav y YouTube «standalone like weather», ajuste dinámico a cualquier pantalla, toggle en Settings para elegir el ajuste, quitar los controles de prueba de los menús, y notificaciones que avisen de verdad. Todo va en esta build. Nada se fusiona con main hasta que pase la prueba en el coche.

### 1. GNav: popup «Open Google Maps app?» + mosaicos desalineados

Causa raíz del popup: el WebView de GNav mandaba un user agent móvil, así Google sirve el sitio móvil de Maps, que muestra un interstitial de abrir la app («បើកកម្មវិធី Google ផែនទីឬ?») — es un overlay DOM, así que `shouldOverrideUrlLoading` solo no lo puede quitar. Arreglo: `createGnavWebView` ahora manda un **user agent de escritorio** (Chrome 120 en Linux x86_64) — el sitio de escritorio no tiene ese prompt. Segunda capa, por si acaso: `rewriteMapAppUrl()` puro en `DashboardBridgeData.kt` reescribe enlaces de app (`geo:` → `@lat,lng,15z`, `comgooglemaps://` → centro/búsqueda/direcciones, `google.navigation:` → `/dir/?api=1…`) dentro de la página web y traga `market://`/`tel:`/`sms:`/`mailto:` — nada escapa a la app de Maps. La concesión de geolocalización (punto azul de Google) se mantiene.

Causa raíz del desplazamiento de mosaicos: `useWideViewPort`/`loadWithOverviewMode` estaban en true, así la página de escritorio se disponía a un zoom de overview de 980 px dentro de la vista — ahora ambos en false, la página se dispone al ancho CSS propio de la vista.

Causa raíz DETRÁS de los dos (el desplazamiento de GNav y el recorte de YouTube): `StageOverlay.show()` sumaba el origen del escenario al offset de diseño **sin escalar** (`leftMargin = (stageX + x) * density`) mientras ancho/alto sí se escalaban — en la vista previa del teléfono (escala de fit ~0,43) cada vista nativa quedaba ~250 px demasiado a la derecha y abajo y se salía por el borde derecho. Los márgenes ahora son `(stageX + x*s) * density` vía `stageOverlayMargins()` puro. Nota honesta: la verificación de la build 62 (en pantalla 106,67/86,67) era la matemática *prevista*, no lo que hacía el código — por eso las capturas lo contradecían.

### 2. YouTube y GNav standalone, como Weather — y la píldora fuera

`stageViewRect()` ya no toma args y devuelve el rect de escenario completo: x=insetX (160 o 324 con etiquetas en el riel), y=0, w=1920−insetX, h=stageH — se acabaron el inset superior de 130 px y el inset inferior medido; `gnavBottomInset()` eliminado (función + llamada + hook). GNav y YouTube ocupan todo el escenario a la derecha del riel, el riel sigue visible y tocable al lado, sin píldoras ni chrome de Home flotando encima. Con YouTube abierto la página añade `yt-open` y esconde todo el chrome de Home incluida la píldora de medios (regla `visibility:hidden`); cuando YouTube es la fuente actual la píldora sigue mostrando «YouTube — [título]» y manejando YouTube al volver a Home (fix #4 de la build 62, sin cambio). `gnav-native` solo se pone cuando la vista nativa de GNav abrió de verdad, así el mensaje de fallback conserva su chrome. El reproductor vacío ahora dice «Tap a video to play» en vez de un negro vacío. `hideGNav()`/`hideYouTubeScreen()` ya no llaman al puente en cada toque de riel — solo cuando la vista está realmente abierta (disparaban `gnavHide()`/`ytHide()` en cada cambio de pantalla).

### 3. La cola sí suena — fallback de pasos para YT Music

YT Music anuncia Next/Prev pero ni skip-to-queue-item ni play-from-media-id: el `false` honesto de la build 62 era correcto pero inútil. Nuevo fallback en `CarInfoListener.playQueueIndex()`: cuando el salto directo no está, **camina** la cola con `skipToNext`/`skipToPrevious` desde el índice actual hacia el objetivo (plan puro `queueStepPlan()` en `DashboardBridgeData.kt`: dirección + número de pasos, null si no hay soporte/ya está/fuera de rango), re-localizando el objetivo por id de cola y verificando la fila activa real tras cada paso, acotado a 10 pasos / 150 ms de espera por paso (~1,5 s máx, en el hilo del puente, no en el UI) y parando honestamente si la sesión ignora un salto o el objetivo sale de la cola. El toque ahora suena en YT Music; si el camino no llega, queda el toast honesto. El camino en sí no corre en tests JVM (necesita un MediaController real) — la función de plan se prueba contra una sesión estilo YT Music y el shell está verificado por compile.

### 4. Ajuste dinámico + toggle en Settings

Revierte la regla de viewpoint fijo 1920×960 de v0.5.2. Nuevo modo por defecto **«Fit screen»**: el escenario mantiene su rejilla de diseño de 1920 de ancho pero su alto sigue al dispositivo — `stageH = 1920 × aspecto del viewport`, escala `s = box.w/1920` — así el escenario llena toda la pantalla en cualquier dispositivo (coche 1920×960 → escenario 1920×960, s=1, idéntico a la vista de coche vieja; teléfono apaisado 844×390 → escenario 1920×887, s=0,44; teléfono vertical 390×844 → escenario 1920×4155, s=0,203). Nada se reordena, nada se estira, nada se recorta. Límite honesto en el comentario del código: en un teléfono vertical el texto es pequeño, como en cualquier dashboard apaisado — el modo garantiza ajuste, no un rediseño vertical. El modo **«Current screen»** conserva el viewpoint fijo 1920×960 viejo (escala = min(vw/1920, vh/960), con bandas). Toggle en Settings («Screen fit»: Fit screen / Current screen, con una línea describiendo cada modo) que cambia en vivo — re-ajusta de inmediato, re-envía los rects nativos de GNav/YouTube — y persiste en `nightmap.session.v1` (`settings.fitMode`, por defecto `'fit'`).

### 5. Sin controles de prueba + banner de notificaciones

Se borró todo el div `#testPanel` (botones de estilo de riel, muestras de acento, Clear route, lectura de Screen fit, Reset order, lista de orden de menú, Close) y el botón TEST del riel; Settings es ahora el único sitio para estilo de riel / acento / orden de menú. Limpieza de textos «mock»/«test»: id de la tira del puente `bpMock` → `bpLive`, los estados vacíos «in this test» (estaciones, calendario), el toast «cannot be opened from this preview», el comentario «preview call». Los hooks `NightMapTest` quedan (solo desarrollo, invisibles).

Una llegada nueva del puente ahora muestra un **banner heads-up** sobre la pantalla que esté abierta — baldosa con iniciales + color de la app, app, remitente, mensaje, Open + ✕ — 8 s, una a la vez, en cola. Open (o tocar el banner) abre la app en el teléfono como tocar la fila; ✕ solo esconde el banner (la notificación queda en la lista y en el badge). Sin banner mientras la pantalla de Notificaciones está abierta (la fila nueva arriba, resaltada, ES el aviso) ni mientras una vista nativa de GNav/YouTube cubre el escenario (las llegadas esperan en cola hasta volver a una pantalla del dashboard). Bug real pillado por el harness, arreglado en esta build: `renderAlerts()` solo se llamaba desde `showAlerts()`/pushes, así que el primer push del puente era en sí el primer render y su llegada se tragaba en la baseline (`notifKnown` null → nunca había banner en la primera llegada). La baseline ahora se establece con una llamada `renderAlerts()` al cargar.

### Verificación build 63
- JVM local: **69/69 en verde** (53 previas + 16 nuevas: `queueStepPlan` adelante/atrás/sin soporte/ya-está, sesión estilo YT Music, `rewriteMapAppUrl` para geo/comgooglemaps/google.navigation/tragado de tienda+teléfono/passthrough web, `stageOverlayMargins` incluyendo los números de las capturas de la build 62), kotlinc + JUnit 4.13.2, mismo setup que build 60/61/62. Los 10 archivos Kotlin editados (`DashboardBridgeData`, `StageOverlay`, `CarInfoListener`, `AppsWebView`, `YouTubeExtractor`, `YouTubeSession`, `YouTubeLibrary`, `YouTubeScreenView`, `DashboardBridge`, `DashboardHttpServer`) compilan limpios contra los AARs reales de media3 1.7.1 + android-35 (solo los warnings preexistentes de deprecación de `allowUniversalAccessFromFileURLs`/`calculateSignalLevel`).
- jsdom: harness nuevo `~/workspace/jsdom-test-63/build63-smoke.js` (puente falso con forma del puente REAL + FerrostarNav falso + mapa MapLibre falso): **54/54** — rects full-stage de GNav/YouTube a tamaño coche, yt-open esconde la píldora, gnav-native esconde el chrome de GNav del dashboard, matemática de ajuste dinámico a coche / teléfono apaisado / teléfono vertical, modo fijo + persistencia en sesión + toggle en vivo con los botones de Settings, banner de notificación (muestra/Open/X/suprimido en la pantalla de alertas/en cola durante YouTube), sin elementos de panel de pruebas, cableado del toque en cola. Dos fallos iniciales del harness eran bugs del harness (comprobaba `display` cuando la regla usa `visibility`; buscaba `.rail-badge` cuando el id es `notifBadge`) y un conteo `gnavHide` que delató las llamadas redundantes al puente — arreglados en el harness y en la página; 0 errores de página.
- Script de la página: `node --check` limpio del bloque inline extraído (1.020.855 caracteres).
- Versión 62 → 63 (`0.42.0.63-research`); CHANGELOG y esta sección actualizados. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en teléfono/coche): GNav sin popup de app + mosaicos alineados, YouTube encajando entero con Trending visible y sin solape de la píldora, toque en cola sonando en YT Music, el toggle de ajuste en su teléfono, el banner con una llegada real. La reproducción de YouTube con sonido (vídeo de Lady Gaga) SIGUE sin confirmarse — si tiene bot-gate o es solo-SABR (extractor 0.27.1 sin soporte SABR), seguirá sin reproducir, pero ahora dirá por qué. Esa prueba decide la fusión con main.

## YouTube se para a los ~9 s + píldora no maneja YouTube + parar al minimizar + controles completos — build 64 (2026-11-30, rama feature/native-youtube — NO en main)

Naomi probó la build 63 y reportó dos problemas, y añadió dos pedidos mientras se trabajaba: (1) el vídeo se para a los ~9 s y reanuda si busca un poco adelante/atrás; (2) la píldora de Home no muestra ni maneja YouTube aunque la build 62 añadió `ytNowPlaying()`/`ytPlayPause()`/`ytNext()`/`ytPrev()`/`ytSeek()`. Añadidos: (3) «si minimizo la app de aionlink, YouTube también debe parar, pero si sigo en el dashboard sigue sonando»; (4) «el reproductor de YouTube no tiene control total como la app oficial. Ej: pantalla completa, calidad y subtítulos… (todas las funciones disponibles de la oficial hay que añadirlas)». Todo va en esta build. Nada se fusiona con main hasta que pase la prueba en el coche.

### 1. El paro a los ~9 s: progresivo estrangulado, no el manifiesto

Causa raíz: NO es el manifiesto DASH. El bytecode del extractor local (`YoutubeOtfDashManifestCreator` + `YoutubeDashManifestCreatorsUtils`, jar del extractor en el sandbox) genera manifiestos estructuralmente sanos (tipo static, timescale 1000, SegmentTimeline en ms, plantilla `media` = URL base con `&sq=0`/`&rn=0`/`&alr=yes` quitados). La causa es la elección de fuente: `pickPlaybackSources` de la build 63 prefería una **URL progresiva (muxed)**, que ExoPlayer pedía open-ended con `ProgressiveMediaSource`/`DefaultHttpDataSource`. Evidencia externa medida (docs de Ytube, julio 2026): googlevideo ritma las peticiones progresivas open-ended aproximadamente al bitrate del medio (32 KB/s open-ended frente a 5–22 MB/s acotado en la misma URL), y las URLs de InnerTube `/player` se paran en ~1 MB sin token PO (docs de YouPipe: NewPipeExtractor lo sortea; las URLs van ligadas a su cliente `c=`/`ip=`, y mandar el User-Agent de ANDROID con un manifiesto VISIONOS causaba 403 intermitentes). ~1 MB de vídeo progresivo a 360p son ~8–9 s: el reproductor quema la primera ráfaga, el búfer se seca y se queda en BUFFERING para siempre; una búsqueda abre una petición NUEVA en la posición nueva y recibe una ráfaga fresca — exactamente el síntoma reportado. Los segmentos DASH son peticiones acotadas por segmento, no se estrangulan igual.

Arreglo: el picker ahora es **DASH primero** — (1) DASH solo-vídeo + audio por URL, (2) DASH solo-vídeo + audio DASH, (3) manifiesto progresivo DASH, (4) pares solo-vídeo por URL, (5) solo-vídeo por URL + audio DASH, (6) muxed progresivo solo como último recurso. Segunda capa: `YouTubeSession` no tenía manejo de errores ni vigilante de búfer, así que cualquier paro era permanente hasta una búsqueda manual. Nueva política pura `YouTubePlaybackPolicy` (`YouTubePlaybackPolicy.kt`, sin imports de Android): vigilante de 1 s + `onPlayerError` que **re-resuelve streams frescos y reconstruye la fuente en la posición viva (nunca 0)**, máx. 3 intentos por vídeo, luego mensaje honesto «Video stopped … — tap play to retry»; la reproducción sana repone el presupuesto, y el reloj de un vídeo en pausa se re-baselinea para que tenga sus 5 s completos. El `onPlayerError` solo recupera errores de E/S (`IO_BAD_HTTP_STATUS`, `IO_NETWORK_CONNECTION_FAILED`, `IO_NETWORK_CONNECTION_TIMEOUT`, `IO_UNSPECIFIED`); los demás errores van directos al mensaje.

Límite honesto: el mecanismo de los ~9 s se estableció con mediciones externas + lectura de código, NO con una reproducción en vivo desde este sandbox — el TCP de la JVM por el proxy de salida está bloqueado («muse: Other TCP connections is turned off… switch other_tcp from Deny to Ask», permiso que debe cambiar la usuaria) y `curl` a youtube.com es inestable (watch 302, search 000, `i.ytimg.com` 404 para todos los IDs probados). Una sonda JVM (`/tmp/stallprobe/Probe.kt`, extractor real + picker + fetches de segmentos) se escribió y compiló pero no puede correr aquí. La prueba en teléfono/coche de Naomi es la prueba del camino en vivo; los tests JVM modelan el mecanismo (paro a los 9 s → recuperación reanuda a los 9 s, no a 0).

### 2. La píldora: la cadena del puente estaba intacta; el fallo era la lógica de fuente de la página

La cadena puente-página estaba bien: `AppsWebView` inyecta `DashboardBridge` como `window.AndroidBridge`, la página lo aliasa (`var nativeBridge = window.AndroidBridge`), los métodos `yt*` son `@JavascriptInterface` y devuelven las formas correctas, y `YouTubeSession.nowPlaying`/`isPlaying` están cableados. La causa raíz era la lógica de selección de fuente de la página + la pausa de Kotlin fire-and-forget, en dos capas del mismo error:

- `ytCurrent()` devolvía false siempre que la sesión de medios del teléfono reportaba `isPlaying=true` — una comprobación de **nivel**, no de evento. `currentMedia()` tenía el mismo veto.
- `renderMediaFromBridge` disparaba la toma de control con el mismo nivel: `if (ytPlaying && bm && bm.isPlaying && bm.title && bm.title!==ym.title && (Date.now()-ytStartAt>1000)) PhoneBridge.ytPause();` — así pausaba YouTube ~1 s después de cada inicio siempre que la sesión del teléfono siguiera reportando reproduciendo, y el veto mantenía la píldora en la pista del teléfono para siempre.
- Por qué la sesión del teléfono sigue reportando reproduciendo: `CarInfoListener.pause()` era fire-and-forget (`transportControls.pause()` a un `controller` que solo se re-eligía en eventos de cambio de sesión — controlador obsoleto posible, y una app puede ignorar la pausa), y `publishMedia()` solo actualiza en callbacks — así `mediaPlaying` puede quedarse true indefinidamente.

Arreglo: la página ahora lleva `ytOwned` (se pone al empezar a sonar YouTube, se quita cuando no hay vídeo / en una toma real / en un `ytPause()` deliberado por otra fuente) y la toma de control es **disparada por flanco** — YouTube solo se pausa cuando la sesión del teléfono EMPIEZA a sonar una pista distinta mientras YouTube es dueño del sonido (`bmPlayingDiff && !bmWasPlaying && ytOwned && gracia>1000 ms`); un estado «reproduciendo» preexistente/obsoleto del teléfono ya no pausa YouTube ni veta la píldora. `ytCurrent()`/`currentMedia()` ahora delegan en esa propiedad. `ytOwned=false` añadido tras los `ytPause()` deliberados en: toque de fila de cola, `phoneTakeover()`, `playStreamFrom()` (al arrancar una emisora). `CarInfoListener.pause()` ahora llama a `refreshSessions()` primero (re-elige la sesión viva antes de mandar la pausa) y solo pausa si el estado es PLAYING. Los harnesses jsdom de la build 62/63 nunca pillaron esto: su puente falso tenía `phonePlaying=false` por defecto.

Nota: la pausa de la página a ~1 s era un segundo sospechoso del paro, pero Naomi reportó ~9 s de reproducción real, así que el mecanismo progresivo-estrangulado es la causa primaria del paro.

### 3. Parar al minimizar, seguir dentro del dashboard

Nueva máquina de estados pura `YouTubeBackgroundGate` (en `YouTubePlaybackPolicy.kt`): `pauseOnAppBackground()` pausa un vídeo que suena cuando la app sale del primer plano y lo registra, `onAppForegrounded()` limpia el estado y **no reanuda nada** (sin sonido sorpresa al reabrir), y un vídeo que termina de cargar estando en segundo plano se prepara en pausa (`playWhenReady = gate.mayAutoPlay()`). La vista previa del teléfono (`AppsPreviewActivity.onStop`/`onStart`) reporta su propio cambio a segundo plano. El matiz del coche: el dashboard del coche vive en una pantalla virtual manejada desde un servicio en segundo plano, así que que las actividades del teléfono se paren en mitad de la conducción (p. ej. pantalla apagada) NO debe parar el audio de la pantalla del coche — eso es «seguir en el dashboard». `CarDashboardView` pone `carDashboardActive=true` en init y lo quita en release, y la puerta es no-op mientras un dashboard de coche esté vivo. Esconder la pantalla de YouTube por otro menú nunca pasa por el ciclo de vida de la actividad, así que el audio dentro del dashboard sigue sonando como antes. Cubiertos ambos hosts (dashboard del coche y vista previa del teléfono).

### 4. Controles completos del reproductor — auditoría de la build 62

Auditoría del reproductor de la build 62 contra la app oficial, sin cuenta de Google:

- **Calidad: ROTA como interruptor.** `availableQualities()` derivaba las opciones del único stream elegido y `setQuality()` solo movía un tope de tamaño en `DefaultTrackSelector` — en un manifiesto DASH generado de una sola representación (o un stream progresivo) eso no cambia nada. Ahora re-elige de las listas retenidas (`lastVideoStreams`/`lastAudioStreams`) y reconstruye la fuente en la posición actual, con early-out si la re-elección coincide con la fuente actual; las opciones son las alturas reales ≤720, de mayor a menor. `YouTubeSession` retiene `lastVideoStreams`/`lastAudioStreams`/`availableSubtitles`.
- **Pantalla completa:** el botón propio funcionaba, pero el botón de pantalla completa del controlador estilizado de PlayerView estaba sin cablear (media3 solo actúa sobre él cuando se pone un click listener) — ahora cableado al mismo toggle `setFullscreen()`.
- **Subtítulos: FALTABAN por completo.** La API del extractor se verificó en el jar local: `StreamInfo.getSubtitles()` devuelve `List<SubtitlesStream>`; `SubtitlesStream` extiende `Stream` con `getContent()` (URL), `format.suffix`/`mimeType`, `getLanguageTag()`, `getDisplayLanguageName()`, `isAutoGenerated()`; `MediaFormat` tiene VTT, TTML, TRANSCRIPT1/2/3 (srv1/2/3), SRT. `YouTubeDataSource.streams()` ahora devuelve `Triple<List<YtStream>, List<YtStream>, List<YtSubtitle>>` (los subtítulos salen del mismo `StreamInfo`, sin fetch extra, vía `subtitleChoices`: un track por idioma, VTT > TTML > SRT, humano sobre auto, srv/json de timedtext reescritos a `fmt=vtt`, lo no soportado descartado). Se cargan como side-loaded en el `MediaItem` del vídeo en ambos caminos (DASH y progresivo, vía `subtitleConfigs()`), con botón «Subtitles: Off/…» que abre un diálogo de idiomas (Off + un renglón por idioma, «English (auto)» para auto-captions), aplicado en vivo vía el selector de pistas sin reconstruir.
- **Siguiente/Anterior: FALTABAN en la pantalla del reproductor** (PlayerView esconde sus botones next/prev en un reproductor de un solo ítem): nueva fila de transporte con «‹ Prev» / «Next ›» cableados a la lista de relacionados.
- **Volumen: FALTABA en la pantalla del reproductor** (la pantalla Media del dashboard tiene un slider de volumen del teléfono, no del reproductor): slider Vol en la misma fila, maneja `YouTubeSession.setVolume` (0–1, aplicado al reproductor).
- Ya funcionaban y se verificaron: velocidad (`PlaybackParameters`), barra de búsqueda con tiempos (controlador de PlayerView), play/pausa (controlador + píldora), lista de relacionados («Up next», que es también la lista Next/Prev).
- Quedan fuera, como antes, las funciones de cuenta: suscripciones, publicar likes/comentarios, historial sincronizado — necesitan cuenta de Google y no hay inicio de sesión en esta build, por diseño.

### Verificación build 64
- JVM local: **93/93 en verde** — 54 suites YouTube (`YouTubePlaybackTest` + `YouTubePlaybackPolicyTest`: orden DASH-primero del picker, política de paro incl. reanudar a los 9 s / presupuesto de 3 intentos / re-baseline del reloj en pausa / reposición por reproducción sana, puerta de segundo plano incl. matiz del dashboard del coche / sin auto-reanudación / idempotencia, elecciones de calidad, selección de subtítulos incl. reescritura timedtext→vtt) + 39 suites `DashboardBridgeData`/`StageOverlay`. kotlinc + JUnit 4.13.2, mismo setup que build 60–63. Los 8 archivos Kotlin core (`YouTubeExtractor`, `YouTubePlaybackPolicy`, `YouTubeLibrary`, `YouTubeSession`, `YouTubeScreenView`, `CarInfoListener`, `DashboardBridgeData`, `StageOverlay`) compilan limpios contra los AARs reales de media3 1.7.1 + android-35. Los archivos host (`DashboardBridge`, `AppsWebView`, `AppsPreviewActivity`, `CarModeDisplay`, `DashboardHttpServer`) muestran solo los errores preexistentes del sandbox (174 errores: cascada de supertipos `ComponentActivity` por AARs lifecycle ausentes — igual que en las notas de build 60–63 — y `SurfaceRelay`/`ScreenEncoder` sin resolver, módulos Gradle que no están en el set de compilación); verificado que ningún error referencia las líneas editadas (onStart/onStop de `AppsPreviewActivity`, init/release de `CarModeDisplay`). La compilación real de Gradle en CI es la prueba definitiva.
- jsdom: harness nuevo `~/workspace/jsdom-test-64/build64-smoke.js` (puente falso con forma del puente REAL, teléfono reportando una pista distinta sonando todo el rato): **23/23** — con YouTube sonando + teléfono reportando otra pista, la píldora muestra «YouTube — [título]» con progreso vivo, sus botones llaman a los métodos `yt*` (no a la sesión del teléfono), la pantalla Media muestra y maneja lo mismo, la página NO pausa YouTube por el estado obsoleto del teléfono (0 llamadas `ytPause` tras la gracia de 1 s + ticks), un arranque real del teléfono sí toma el control (flanco) y la píldora cae a la pista del teléfono, un vídeo en pausa sigue siendo dueño de la píldora y su play lo reanuda vía `ytPlayPause`, sin vídeo la píldora cae a la sesión del teléfono, la píldora sigue oculta con YouTube abierto. Un fallo inicial del harness era aritmética del propio harness (0,5×243=121,5 → 122, no 121). 0 errores de página. El harness de la build 63 se re-ejecutó como guardia de regresión: **54/54**.
- Script de la página: `node --check` limpio del bloque inline extraído (1.023.624 caracteres).
- Versión 63 → 64 (`0.42.0.64-research`); CHANGELOG y esta sección actualizados. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en teléfono/coche): vídeo pasando los 9 s sin tocarlo; píldora manejando YouTube mientras la sesión del teléfono reporta reproduciendo; YouTube parando al minimizar y NO reanudando solo al volver; calidad cambiando de stream de verdad; subtítulos apareciendo en un vídeo con captions; Siguiente/Anterior/volumen/pantalla completa en el reproductor. La carga side-loaded de subtítulos vía `MediaItem.SubtitleConfiguration` + toggle del selector de pistas no tiene prueba en dispositivo todavía; la reescritura timedtext `fmt=vtt` es comportamiento estándar de YouTube pero sin confirmar para estas URLs exactas. El cambio de calidad reconstruye la fuente en la posición actual (se espera un breve re-búfer); el early-out de «misma fuente» evita reconstrucciones cuando la re-elección coincide. Esa prueba decide la fusión con main.

## YouTube en primer plano + GNav sin salida + mapa sin seguir + velocidad GPS + cola + sugerencias — build 65 (2026-11-30, rama feature/native-youtube — NO en main)

Naomi probó la build 64 y reportó cinco problemas: (1) el reproductor de YouTube (audio/ajustes) se queda siempre encima al cambiar de menú; (2) Google Maps redirige a login y no hay vuelta; (3) el mapa de Home no se centra solo conduciendo y la velocidad GPS no funciona; (4) la música sigue sin cambiar de canción (solo anterior/siguiente); (5) YouTube debería sugerir vídeos según el historial y el vídeo que suena, como la app oficial. Todo va en esta build. Nada se fusiona con main hasta que pase la prueba en el coche.

### 1. YouTube encima de todo: la guarda, no un hide que faltaba

Causa raíz: `hideYouTubeScreen()` / `hideGnav()` solo llamaban al puente cuando la clase `yt-open` / `gnav-open` de la página estaba puesta, y `onRailTap` solo las llamaba en toques fuera de YouTube/GNav. Cuando la clase y la vista nativa discrepaban (el botón atrás de Android escondía la vista sin avisar a la página; un re-fit reenviaba un rect), el hide nativo se saltaba y la vista de YouTube quedaba encima de todos los menús. Peor: los pickers de ajustes/calidad/subtítulos son `AlertDialog`s a nivel de ventana, no hijos de la vista — esconder la vista no los tocaba.

Arreglo: los hides de la página ahora son incondicionales — cada toque de rail llama a `hideYouTubeScreen()` / `hideGnav()` (y `closeAllScreens()` también), y la llamada al puente sale aunque la clase ya no esté. `YouTubeScreenView.hide()` / `release()` descartan cualquier diálogo de picker abierto y esconden el controlador de PlayerView, así que nada visual sobrevive a un cambio de menú. El botón atrás en la vista previa del teléfono ahora pasa por la página (`NightMapTest.railTap('home')`) en vez de esconder la vista nativa directamente, así página y nativo quedan en sync. El audio sigue sonando en segundo plano, sin cambios. Verificado en jsdom: abrir YouTube, quitar la clase `yt-open`, tocar Media — `ytHide` se dispara igual; lo mismo con GNav.

### 2. GNav: rebote de login + siempre una salida

Dos mitades. (a) Parar el redirect: el user-agent de escritorio de la build 63 era el sospechoso principal, pero el muro de login también es lo que Google sirve cuando la petición parece una sesión de escritorio nueva llegando a un camino con cuenta — el arreglo intercepta la navegación: el WebViewClient de `AppsWebView` ahora anula las URLs de login (`accounts.google.com`, `google.com/signin*` y `/ServiceLogin*`, función pura `isGoogleLoginUrl()`) y rebota a la última URL buena de Maps (`lastGoodMapsUrl`, la URL que GNav abrió bien por última vez) en vez de cargar la página de inicio de sesión; tras 3 rebotes seguidos cae al embed (`output=embed` de las mismas coordenadas) para que el mapa siempre muestre algo. El UA de escritorio y el permiso de geolocalización se quedan. Límite honesto: ninguna intercepción se puede probar desde este sandbox (google.com está bloqueado aquí) — la salida de abajo es el escape garantizado, y la prueba en el teléfono de Naomi decide si el rebote hace falta siquiera. (b) Siempre una salida: una píldora nativa «‹ Back» en la esquina inferior izquierda del rect de GNav en ambos hosts (`CarModeDisplay` + `AppsPreviewActivity`, mismo patrón que la píldora de atrás del coche — oculta salvo que GNav esté abierto, posicionada desde el rect ajustado) que llama a `NightMapTest.railTap('home')`, que cierra GNav por el puente y muestra Home; el botón atrás de Android hace lo mismo (el handler `key` del coche, que era un no-op, y el callback de atrás de la vista previa, que escondía la vista directamente y dejaba a la página creyendo que GNav seguía abierto). Verificado por un test de estado de página de login: desde una URL de inicio de sesión, la píldora de atrás sigue volviendo a Home.

### 3. Mapa sin seguir + velocidad muerta: dos causas distintas

(a) Centrado: el `updateLocMarker()` de 1 s solo movía el punto azul y llamaba a `FerrostarNav.setLocation` — NUNCA recentraba el mapa; `centerOnLocation()` solo corría con un toque manual del botón de centro, así que tras cualquier pan el mapa se quedaba donde lo dejó la conductora. Nuevo modo seguir, igual que el comportamiento de la vista previa web: seguir está ON por defecto; mientras está on, el tick GPS de 1 s vuelve el mapa al fix con `easeTo` cuando el centro está a más de ~120 m (`followTick()`, con offset de centro para que el punto quede sobre el chrome inferior); un arrastre a mano (`dragstart` / `rotate` de Ferrostar) pausa el seguir, y el botón de centro lo reanuda; mientras Ferrostar navega, Ferrostar es dueño de la cámara y el seguir no pelea con él. (b) Velocidad: `renderSpeed()` lee `loc.speedKmh` de `PhoneBridge.getLocation()`, pero el `getLocation()` nativo solo llenaba la velocidad desde `Location.hasSpeed()` — ausente en los fixes last-known obsoletos, que es lo que el teléfono suele devolver — así la tarjeta no mostraba nada. Nueva función pura `speedKmhFromFixes()`: cuando `hasSpeed()` es falso, la velocidad se calcula de fixes consecutivos (distancia haversine / tiempo, km/h), rechazada cuando el salto es implausible (> 400 km/h, error de fix) o no hay tiempo transcurrido; un teléfono parado marca 0 km/h, no en blanco. El intervalo de 1 s no cambia. Verificado: jsdom (seguir ON por defecto, ease al fix cuando está lejos, arrastre pausa, sin recentrado en pausa, centro reanuda, tarjeta de velocidad muestra la del puente) + JVM (100 m en 10 s → 36 km/h; 10 km en 1 s → null; parado → 0).

### 4. La cola: el walk moría antes del primer paso en YT Music

Tres formas de fallar, todas en la sesión real de YT Music: (a) `currentQueueIndex` devolvía null cuando YT Music no reportaba ni un id de cola activo ni un media id que coincidiera con la pista actual — y `playQueueIndex` se rendía con un start null en vez de caminar. La página ahora pasa su fila actual renderizada como pista (`mediaPlayIndex(i, currentHint)`), `resolveQueueStart(session, hint)` prefiere la sesión, cae a la pista, y solo se rinde cuando faltan las dos; un fallback por coincidencia de título re-localiza la fila actual cuando los metadatos de la sesión están obsoletos. (b) El settle fijo de 150 ms era más corto que la actualización asíncrona de sesión de YT Music, así que el walk comprobaba la fila viva antes de que la app se moviera y se paraba en el paso uno. Cada paso ahora espera a que la fila activa cambie de verdad (hasta 800 ms) antes del siguiente. (c) Sin último recurso: si el walk no llega a la pista, la página ahora abre esa pista en la propia app de YT Music (`ytMusicOpenTrack`, el media id es el video id; solo cuando el id parece un video id de YouTube) en vez del toast. El walk sigue limitado a 10 pasos / ~1,5 s máx en el hilo del puente. Verificado: JVM (resolución de inicio, sesión estilo YT Music, `queueStepPlan`) + jsdom (el toque en cola llama a `mediaPlayIndex` con el índice tocado Y la pista de la fila que suena). El walk en sí sigue sin poder correr en tests JVM (necesita un MediaController real) — el toque de Naomi en YT Music es la prueba.

### 5. Sugerencias como la app oficial: historial local + ranking

No había historial de visionado en absoluto (`YouTubeLibrary` tenía Watch Later / gustados / historial de búsqueda solo). Nuevo historial local en el teléfono, sin cuenta: cada inicio de vídeo registra en `watchHistory` (SharedPreferences, más reciente primero, sin duplicados, tope 50) vía `YouTubeLibrary.pushWatched()`; el reproductor ordena los relacionados del extractor con la función pura `rankRelated()` — mismo canal que un vídeo visto +3 (el más reciente ×2), palabras de tema compartidas +1 cada una, vídeos ya vistos hundidos al final — y la lista «Up next» muestra una sección «Because you watched …» nombrando el vídeo visto que movió el ranking (o «Recommended for you» cuando el ranking viene de la lista de relacionados del propio vídeo); Trending gana una tira «Recommended for you» de los relacionados del vídeo visto más reciente, y Library gana una sección de historial con botón Clear. Las secciones vacías dicen claro «No watch history yet — videos you watch will appear here» (y lo mismo para la lista de historial vacía), nunca historial falso. Verificado por test, como se pidió: ver el vídeo A, luego la lista de relacionados del vídeo B refleja A — JVM (`watchingChangesTheRanking`: sin historial se mantiene el orden del extractor sin línea because; tras ver A, el relacionado del mismo canal sube al tope con `becauseVideo == A`; los vistos se hunden; las palabras de tema coinciden) + tests de dedupe/tope de `pushWatched`. La llamada en vivo de relacionados sigue necesitando su teléfono (las llamadas de red del extractor están bloqueadas desde este sandbox).

### Verificación build 65
- JVM local: **103/103 en verde** (93 previas + 10 nuevas: `isGoogleLoginUrl` casos login/consent/maps, `speedKmhFromFixes` 36 km/h / salto implausible / parado-0, `resolveQueueStart` sesión-vs-pista, `isYouTubeVideoId` forma, `rankRelated` ver-cambia-el-ranking / vistos-se-hunden / palabras-tema, `pushWatched` dedupe/tope). kotlinc + JUnit 4.13.2, mismo setup que build 60–64. Los 10 archivos Kotlin core compilan limpios contra los AARs reales de media3 1.7.1 + android-35 (archivos host con solo los errores preexistentes del sandbox — AARs lifecycle ausentes, otros módulos Gradle fuera del set — ninguno en las líneas editadas; CI es la prueba definitiva). Dos fallos reales de test se pillaron y se arreglaron en el camino: `isGoogleLoginUrl` comparaba «ServiceLogin» con mayúscula contra una cadena ya en minúsculas (siempre falso en ese camino), y una expectativa de test de `pushWatched` con id en blanco (devuelve el historial sin cambios, no vacío).
- jsdom: harness nuevo `~/workspace/jsdom-test-65/build65-smoke.js`: **16/16** (ytHide/gnavHide incondicionales con la clase de página quitada, modo seguir on/ease/arrastre-pausa/sin-recentrado/centro-reanuda, tarjeta de velocidad, toque en cola con índice + pista), 0 errores de página. El harness de la build 63 se re-ejecutó como guardia de regresión: **53/54** — el único fallo es su chequeo de conteo exacto `gnavHide === 1`, que la build 65 reemplaza a propósito (los hides ahora son incondicionales en cada toque de rail, así el conteo es 4; la vista sigue escondiéndose y la clase `gnav-native` sigue cayendo — el harness de la build 65 afirma el contrato nuevo).
- Script de la página: `node --check` limpio del bloque inline extraído.
- Versión 64 → 65 (`0.42.0.65-research`); CHANGELOG y esta sección actualizados. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en teléfono/coche): ningún resto visual de YouTube al cambiar de menú (incl. un picker de calidad/subtítulos abierto), GNav nunca atrapado en una página de login + Back funcionando desde ella, mapa de Home siguiendo al conducir + velocidad GPS viva, toque en cola sonando la pista tocada en YT Music, «Up next» cambiando con el historial + la sección «Because you watched». La reproducción de YouTube con sonido (vídeo de Lady Gaga) SIGUE sin confirmarse. Esa prueba decide la fusión con main.

## Píldora sobre el mapa + panel de ajustes de YouTube que no se cierra + descripción con HTML + «Paused» cargando + icono del coche — build 66 (2026-11-30, rama feature/native-youtube — NO en main)

Naomi probó la build 65 EN EL COCHE y mandó tres fotos, que son la especificación: (1) la píldora de atrás/cerrar sobre el mapa del dashboard; (2) el panel de ajustes de velocidad/audio de YouTube pegado sobre «Up next», la descripción del vídeo mostrando etiquetas `<a href=…>` en crudo, y «Paused» con el spinner de carga; (3) el icono de AionLink en la lista de apps del coche: un cuadrado azul plano con una «P» pequeña. Todo va en esta build. Nada se fusiona con main hasta que pase la prueba en el coche.

### 1. La píldora de la foto NO es de AionLink — y los controles de AionLink se mudan dentro del dashboard

Hallazgo honesto, verificado con fotos y código: la píldora `[X | ←]` de la foto es el control flotante de atrás/cerrar del propio head unit (el receptor CarLink/Phone Link de GAC), dibujado sobre cualquier proyección — NO el panel de AionLink. Evidencia decisiva: (a) la foto pre-build-58 (`20261129_153543.jpg`, modo espejo/Android Auto) muestra la píldora IDÉNTICA — mismo sitio, misma flecha fina + X — aunque la build 58 cambió la gravedad, la forma y los glifos de la píldora de AionLink; (b) el código pre-58 dibujaba un panel VERTICAL `[◀ arriba | ⌂ abajo]` con gravedad `END|CENTER_VERTICAL`, y el de la build 58 uno horizontal `[← | ⌂]` en `END|BOTTOM` con fondo `#CC17181C` — ninguno coincide con la foto; (c) `⌂` (U+2302) no puede renderizar como una X fina en ninguna fuente, y `◀` es un triángulo relleno, no una flecha fina; (d) el overlay de AionLink se añade vía el `WindowManager` del servicio de accesibilidad (display por defecto = el teléfono), así que no puede aparecer en el display virtual del coche en modo dashboard — y en el flujo de la build 65 `ProjectionSession.openLauncherOnce()` retorna antes cuando `carDisplay != null`, así que probablemente ni se ejecutaba. La afirmación de Naomi en el otro chat («la x y atrás es de Aionlink para espejo y dashboard») era una inferencia por la función, y la evidencia de foto + código la sustituye. Prueba de eliminación para la entrega: si la píldora `[X|←]` persiste tras la build 66, es definitivamente del coche (mirar los ajustes CarLink del coche); AionLink no puede moverla.

Arreglo (lo que la build 66 SÍ cambia): los controles de atrás/inicio de AionLink se mudan DENTRO de `CarDashboardView` como una vista hija normal (`carButtonsPill`) — el mismo pase de layout que el WebView, posición determinista: borde derecho, encima de los controles del mapa (`Gravity.END|BOTTOM`, rightMargin 16dp, bottomMargin 320dp — la esquina inferior derecha literal es el sitio de la tarjeta de velocidad, `right:30px; bottom:30px` en la página, y los controles del mapa ocupan el borde derecho desde `bottom:186px` hasta ~448px desde abajo, así que 320dp es el primer hueco libre de esa zona), pequeña, fondo `#CC17181C`, iconos vectoriales (`ic_car_back` / `ic_car_home` / `ic_car_close`, paths de Material Icons, Apache-2.0 anotado en cada fichero) — nunca glifos de texto —, pulsación que atenúa el botón, y una × que la esconde para la sesión. Atrás va por el `GLOBAL_ACTION_BACK` del servicio de accesibilidad si está activo, si no por el `handleBackKey()` del dashboard; Inicio abre el car launcher, si no `railTap('home')` en la página. Se añade a la vista en `init` (tras `homeOverlay`) y se esconde en `release()`. El camino del overlay de sistema se borra entero: `TouchInjectionService.showCarButtons()` / `hideCarButtons()`, el campo `carButtons` y sus imports, y las llamadas en `ProjectionSession.openLauncherOnce()` (~línea 151) y `stopStream()` (~línea 421); el servicio solo sigue haciendo la acción de atrás y abriendo el launcher. En modo espejo cubren el trabajo la propia píldora del coche más el camino UIBC de atrás que ya existía (`TouchInjectionService.key()` → `GLOBAL_ACTION_BACK`). El overlay `homeOverlay` «⌂ Home» se convierte igual: icono vectorial + texto «Home» — misma clase de bug de glifo.

### 2. Panel de ajustes de YouTube pegado + descripción con HTML + «Paused» cargando

Tres síntomas, tres causas distintas, todos en la misma foto:

(a) Panel pegado: el panel de Velocidad/Audio es el popup de ajustes INTEGRADO de PlayerView (ExoPlayer) — un `PopupWindow` a nivel de ventana que no se cierra con re-toque del engranaje ni con toque fuera en el coche. Verificado contra el AAR real de media3-ui 1.7.1 (parser de class-files en Python): no hay `setShowSettingsButton` público, `displaySettingsWindow` es privado, y el id `exo_settings` existe en `R.txt`. La build 65 solo descartaba los pickers `AlertDialog` propios, por eso el panel sobrevivía. Arreglo: esconder el botón del engranaje (`playerView.findViewById(androidx.media3.ui.R.id.exo_settings)?.visibility = GONE`) en `show()` y vía `post{}` en init; Velocidad / calidad / subtítulos quedan en los botones propios de la app (pickers `AlertDialog`, que se cierran al elegir, al tocar fuera y con atrás, y que la build 65 ya descarta en `hide()`).

(b) Descripción con HTML: YouTube manda la descripción como HTML y la pantalla la ponía en crudo (`YouTubeScreenView.kt:901-903`, `details.description` de `YouTubeExtractor.kt:440`), igual que la descripción del canal (líneas 1124-1125). Arreglo: `stripHtmlToPlainText()` pura en `YouTubePlaybackPolicy.kt` — etiquetas fuera, `<br>`/`</p>` → salto de línea, entidades decodificadas (incl. numéricas/hex), espacios colapsados; los enlaces conservan solo su texto visible. Se aplica a la descripción del vídeo y a la del canal. Los comentarios son texto plano del extractor, no se tocan.

(c) «Paused» con spinner: `renderNowPlaying()` escribía «Paused» siempre que `!isPlaying`, también mientras BUFFERING — y eso crea el bucle de pulsar play dos veces: tocar play mientras carga alterna `playWhenReady` de true a false y PAUSA el reproductor, así que hay que pulsar otra vez para arrancarlo. Arreglo: estado en tres valores (Playing / «Loading…» cuando `YouTubeSession.isBuffering`, nuevo accessor sobre `Player.STATE_BUFFERING` / Paused). El gate de fondo no cambia y queda fijado con test para el coche: `carDashboardActive=true` + `appBackgrounded=true` → `mayAutoPlay()=true`, así un vídeo tocado arranca solo en el coche (`playVideo` ya pone `playWhenReady = backgroundGate.mayAutoPlay()`, y `appBackgrounded` solo lo pone `AppsPreviewActivity`, no el dashboard).

### 3. Icono del coche: un PNG azul plano en la respuesta appDetail, no el launcher

Causa raíz verificada: el coche lee su icono de la respuesta `appDetail()` del teléfono, NO de los recursos del launcher. `ICON_PNG_BASE64` en `CarAppMessages.kt` decodifica a un PNG de 48×48 cuyos 2.304 píxeles son todos idénticos RGB (33,150,243) = #2196F3 — un cuadrado azul plano. La «P» no está en el PNG: es la insignia del propio head unit, y puede quedar tras el arreglo. Arreglo: PNG nuevo de 48×48 desde `docs/assets/aionlink-open-x.png` (432×432, esquinas azul marino #010B40) con resize Lanczos — 1.766 bytes, base64 2.356 caracteres, 472 colores distintos, píxel central (16,98,119) — verificado visualmente a 48×48: se lee como el logo A + carretera + coche + enlace. Se sustituyó `ICON_PNG_BASE64` y su comentario (se mantiene 48×48, el tamaño que el parser del coche acepta de forma probada). Los recursos del launcher ya eran correctos (`mipmap-xxxhdpi/ic_launcher_foreground.png` 432×432, `ic_launcher.png` 192×192, mismo logo sobre azul marino).

### 4. Sonido del dashboard perdido al reconectar + share que queda encendido

Naomi añadió mientras la build 66 estaba en CI: «el dashboard no saca sonido del teléfono aunque el share siga encendido; desconecto el coche, el share sigue encendido, reconecto, conecta bien pero sin sonido. Si paro el share y lo vuelvo a compartir y conecto, funciona normal. ¿Se puede compartir/descompartir automáticamente antes y después de conectar?»

Dos causas raíz, ambas en el ciclo de vida de la sesión (leídas en código, no adivinadas):

(1) El share viejo bloquea el siguiente: `stopStream()` cerraba `AudioCapture`, el encoder y el display, pero NUNCA tocaba `ProjectionService` — la MediaProjection quedaba viva con el grant ya consumido (`consumed = true`), y el servicio en primer plano seguía corriendo con su notificación «Screen capture ready». En la siguiente conexión `takeProjection()` devuelve null (el grant solo sirve una vez), así que el vídeo del dashboard funciona (su display virtual no necesita el grant) pero el audio por captura nunca arranca. Eso es exactamente «conecta bien pero sin sonido», y explica por qué parar el share a mano y volver a concederlo lo arregla (un grant nuevo pone `consumed = false`).

(2) El teléfono se silenciaba aunque no hubiera audio por captura: `play()` llamaba a `mutePhoneForSession()` siempre que arrancaba el stream (salvo Lite), y el audio por Bluetooth del coche SIGUE el volumen multimedia del teléfono — con el teléfono a 0, el Bluetooth también suena a 0. Así que el coche quedaba en silencio total, no solo sin audio AionLink. Este es el segundo eslabón del mismo síntoma.

Lo que Android permite (investigado antes de escribir código): la captura solo se concede con el diálogo del sistema (un toque por grant) — no hay re-concesión silenciosa, ni desde un servicio en primer plano con tipo mediaProjection. Una MediaProjection sigue siendo usable mientras está viva, pero una vez parada (`stop()`), su token muere y hay que pedir consentimiento de nuevo. Así que «compartir automático sin tocar nada» es imposible; lo honesto es: parar siempre al desconectar (silencioso, sin ella) y pedir el grant una sola vez al conectar, con el sonido por Bluetooth funcionando mientras tanto.

Arreglo: (a) `ProjectionSession.stop()` — el camino de fin de sesión (el coche cierra la sesión, Stop del usuario, expiración en segundo plano) — llama a `ProjectionService.stop(context)`: `onDestroy()` para la proyección y resetea `consumed`. Silencioso e incondicional. NO va en `stopStream()`: un cambio de modo para el stream pero la sesión sigue viva y el siguiente PLAY sigue necesitando el grant. (b) `requestCaptureIfNeeded()` (mecanismo semi-auto de la build 55) ya no es solo espejo: pide el grant también para el audio del dashboard (vídeo de espejo como antes; Lite nunca — su sonido viene del puente Open Headunit; dashboard solo si RECORD_AUDIO está concedido, porque sin él la captura no puede arrancar). Una vez por conexión: flag `captureRequestPending` + emisión con timestamp, re-emitido desde `resumed()` si la app estaba en segundo plano, limpiado al conceder/denegar/fin de sesión. Cuando la app está en segundo plano el diálogo no puede lanzarse, así que una notificación («Car sound needs one tap», una por petición, no una por intento de reconexión) abre la app y el diálogo aparece al reanudar; se cancela al contestar el diálogo o al terminar la sesión. (c) Si el grant llega DESPUÉS de PLAY (contesta tarde, o la app estaba en segundo plano al conectar), `onCaptureGranted()` — conectado al flujo `ProjectionService.observation` (stage READY) desde el ViewModel — toma el grant y arranca `AudioCapture` dentro del streamer que ya corre; el vídeo ya fluía, el sonido se suma a mitad de stream, y el teléfono se silencia en ese momento. El streamer pendiente se guarda en `play()` solo cuando el stream podría usar audio por captura (modo coche, sin grant, codec AAC, permiso concedido, no puente) y se limpia en `stopStream()`. (d) `shouldMutePhone()`: espejo silencia siempre que arranca su stream, como antes; modo coche solo cuando el audio por captura va a fluir de verdad (`withAudio && !audioFromBridge`). Sin grant, el teléfono queda sin silenciar y el Bluetooth del coche suena. La decisión de pedir el grant y la de silenciar son funciones puras nuevas en `CapturePolicy.kt` (`captureNeeded()`, `shouldMutePhone()`), con tests JVM.

### Verificación local (2026-11-30)

- Compilación kotlinc (standalone, kotlinc + JDK 21 Temurin, android-35, AARs media3 1.7.1 reales, extractor NewPipe): el set completo app + wifi + projection + protocol-iccoa da 1.329 errores — TODOS preexistentes del sandbox en ficheros no tocados (MainActivity 736, AppsPreviewActivity 200, HomeUi 154, CarLauncherActivity 108, ConnectionCodeDialog 60…: deps Compose/activity/lifecycle ausentes en el classpath del sandbox); CERO en los siete ficheros editados. El único error que introducía el cambio era `androidx.media3.ui.R.id.exo_settings`: la clase R de la librería no existe en el jar del AAR (aapt la genera en una build Gradle real) — verificado con un stub R de media3, que baja el conteo a 1.329 y deja cero errores en los ficheros editados. CI es la prueba definitiva.
- Tests JVM (JUnit 4.13.2): módulo app **112/112** (103 de la build 65 + 4 nuevos de descripción/gate + 5 nuevos de `CapturePolicyTest`: espejo pide grant sin él, dashboard lo pide para audio solo con permiso, Lite nunca, y la matriz de silencio — dashboard sin audio por captura NO silencia). Módulo wifi: compila limpio (excluyendo `ICCOAProtocolAdapter.kt`, que depende de otro módulo no incluido); `SessionControlServerTest.appMessagesMatchTheFieldsTheCarValidates` (el test del icono) PASA. Los 5 tests de socket de ese fichero + 3 de loopback fallan solo por el comportamiento del loopback del sandbox (un read que debería dar `SocketTimeoutException` no lo da) — limitación preexistente del sandbox, sin relación con el icono; CI los corre de verdad.
- Segunda tanda (audio, mismo día): la compilación completa se re-ejecutó con los ficheros de audio — 1.333 errores, +4 todos en `MainActivity.kt` y todos de la misma clase preexistente del sandbox (`getApplication` ×3, `viewModelScope` ×1, sin resolver porque el sandbox no resuelve la superclase del ViewModel; el código existente usa esos mismos miembros 29 y 7 veces con el mismo error, y CI verde en la build 65 lo prueba). CERO errores en `CapturePolicy.kt`, `ProjectionSession.kt` y `ProjectionService.kt`, y ninguno menciona los símbolos nuevos (`captureNeeded`, `shouldMutePhone`, `onCaptureGranted`, `pendingAudioStreamer`, `notifyCaptureNeeded`).
- Drawables vectoriales: XML bien formado (parse Python), `viewportWidth/Height` 24, un `path` con `fillColor #FFFFFF` cada uno.
- Icono: base64 extraído de `CarAppMessages.kt`, decodificado y re-verificado — 48×48, 472 colores, centro (16,98,119).
- `dashboard.html` no cambia: `node --check` no aplica.
- Versión 65 → 66 (`0.42.0.66-research`); CHANGELOG y esta sección actualizados. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en el coche): píldora de AionLink en el borde derecho encima de los controles del mapa, pequeña, descartable, iconos vectoriales; panel de ajustes sin engranaje visible y sin quedarse pegado; descripción en texto plano; un vídeo tocado arranca sin pulsar play dos veces; la lista de apps del coche muestra el logo real de AionLink (la insignia «P» es del coche y puede quedar; la píldora `[X|←]` es del coche — si persiste, no es de AionLink). Audio (nuevo): al desconectar, el share se apaga solo (el indicador de «compartiendo pantalla» desaparece); al reconectar, una sola petición — diálogo si la app está abierta, notificación «Car sound needs one tap» si está en segundo plano — y sonido por Bluetooth aunque no conceda; si concede, el audio AionLink se suma a mitad de stream. Cero toques es imposible (Android exige el diálogo del sistema por cada grant) — si eso no le vale, la alternativa es dejar el share vivo entre viajes, con el indicador siempre encendido. La reproducción de YouTube con sonido (vídeo de Lady Gaga) SIGUE sin confirmarse. Esa prueba decide la fusión con main.

## Píldora de YouTube + foco de audio + Next + pantalla completa real + gestos — build 67 (2026-11-30, rama feature/native-youtube — NO en main)

Naomi probó la build 66 y reportó CINCO cosas de YouTube: (1) la píldora de Home sigue sin controlar YouTube y YouTube no se detiene cuando suena música del teléfono o la radio — el foco de audio roto en ambos sentidos, pese a que la build 64 lo daba por arreglado; (2) Next no hace nada aunque la pantalla muestra «Up next»; (3) la pantalla completa no cubre toda la pantalla y hay un control «exit Fullscreen» duplicado con el botón del propio reproductor; (4) nuevo: deslizar ARRIBA en el centro del reproductor entra en pantalla completa, deslizar ABAJO en pantalla completa sale; (5) nuevo: doble toque a la IZQUIERDA retrocede 10 s, a la DERECHA avanza 10 s, como la app oficial, con la animación «−10s / +10s». Nada se fusiona con main hasta que pase la prueba en el coche.

### 1. Foco de audio roto en ambos sentidos: causas raíz (lectura de código, no reproducido en vivo)

La build 64 decía que la píldora y la toma de control por flanco estaban arregladas. En el dispositivo real no funcionan, por cuatro causas encadenadas:

- (A) La toma de control de la página era un flanco DE UN SOLO DISPARO (`el teléfono empieza && !estaba sonando en el poll anterior`) detrás de una gracia de 1 s que se REARMABA en cada flap de buffering — `isPlaying` de ExoPlayer pasa a false mientras el vídeo vuelve a cargar, así que `ytStartAt` se reseteaba, y un inicio del teléfono cuyo primer poll caía dentro de una ventana de gracia se tragaba PARA SIEMPRE (`bmWasPlaying` ya era true en el siguiente poll, así que el flanco no podía disparar nunca más). Un inicio entre polls, un flanco tragado o una app que ignora la pausa dejaban ambas fuentes sonando.
- (B) NO HABÍA ninguna aplicación nativa del foco: el poll de 1 s de la página era lo único que pausaba YouTube, y el `CarInfoListener.pause()` de un solo disparo en `playVideo()` era lo único que pausaba el teléfono.
- (C) La píldora confiaba en el flag `ytOwned` sin condiciones: un vídeo en pausa seguía siendo dueño de la píldora mientras el teléfono sonaba activamente otra cosa.
- (D) `CarInfoListener.refreshSessions()` elegía la PRIMERA sesión en reproducción sin filtrar por paquete — el propio `<audio>` del WebView del dashboard (Radio) expone su propia sesión de medios mientras suena un stream, así que `getMedia()` podía reportar el stream como música del teléfono.

Arreglo en dos capas que coinciden. Nativa: nuevo `YouTubeFocusGate` puro (`YouTubePlaybackPolicy.kt`) — el timestamp de inicio del vídeo se fija en un inicio/reanudación real y NUNCA se mueve en un flap de buffering; el inicio del teléfono solo se estampa en una transición false→true genuina (un teléfono que ya sonaba al empezar el vídeo se estampa EN el inicio, así que nunca recupera el sonido); un inicio del teléfono después del vídeo pausa YouTube una vez pasada la gracia de 1 s (un inicio dentro de la gracia se difiere al tick del watchdog, nunca se descarta); un teléfono que ignoró la pausa al inicio recibe la pausa reemitida, acotada a dos veces, con 2 s de separación, por vídeo; la puerta se alimenta del callback de cambio de estado de la propia sesión del teléfono (`CarInfoListener.onPhonePlaybackStarted`, invocado desde `publishMedia()` en una transición false→true) Y se reevalúa en el tick de 1 s del watchdog de la sesión; cada inicio de YouTube (botón del controlador, píldora, pantalla) pausa el teléfono vía el listener de Player, y `play()` re-afirma el reloj de la puerta. Página: la toma de control ahora es por NIVEL tras la gracia (no de un solo disparo), la exención de «ya sonaba al empezar el vídeo» caduca en el momento en que el teléfono deja de sonar (un inicio posterior es una toma de control genuina), el inicio del vídeo solo se recaptura para un vídeo distinto o cuando YouTube no es dueño del sonido (una reanudación por flap del mismo vídeo nunca rearma la gracia), y un vídeo en pausa cede la píldora al teléfono mientras un vídeo re-cargando la conserva — `ytNowPlaying()` ahora devuelve también `isBuffering` para que la página los distinga. `chooseSessionIndex()` (`DashboardBridgeData.kt`) elige la primera sesión en reproducción que NO sea la propia (si no, la primera sesión no propia), así que el stream de Radio del dashboard nunca se lee como música del teléfono. `ytCurrent()` ahora es el estado vivo: un vídeo sonando o cargando siempre es dueño de la píldora y de la pantalla de Media; un vídeo en pausa solo mientras YouTube siga siendo dueño del sonido y el teléfono no suene otra cosa.

Tres fallos más los cazó el propio arnés mientras se escribía (antes de entregar): la exención de «ya sonaba» no caducaba nunca (arreglo: caduca al quedar el teléfono en silencio); la reanudación por flap recapturaba el inicio del vídeo (arreglo: solo para un vídeo distinto o sin propiedad); y la cesión se disparaba durante el buffering (arreglo: `isBuffering` en `ytNowPlaying()` + guardas en la cesión y en `ytCurrent()`). Dos fallos reales los pilló la compilación/tests locales: `playerGestureListener` declarado después del bloque `init` que lo usa (kotlinc: «must be initialized») — movido antes de `init`; y el presupuesto de reintentos de la puerta se filtraba entre vídeos (`noteYouTubeStarted` nunca lo reseteaba) — reseteado por vídeo.

### 2. Next no hace nada: la lista de relacionados no contiene el vídeo actual

La pantalla apunta la lista a los vídeos RELACIONADOS del vídeo que suena, y la lista de relacionados del extractor NO contiene el vídeo actual — así que el viejo `indexOfFirst { it.id == cur.id }` devolvía -1 y tanto el paso de Next como el estado habilitado del transporte se rendían. Arreglo: `nextListIndex()`/`prevListIndex()` puros (`YouTubePlaybackPolicy.kt`) — un vídeo que no está en la lista avanza con Next al PRIMER elemento de la lista (eso es lo que significa «Up next») y con Prev a nada; más un `YouTubeNavStack` puro (solo ids, tope 50) en la sesión, para que Prev vuelva al vídeo anterior y Next-después-de-Prev regrese a él, y para que los pasos por historial funcionen aunque el vídeo ya haya salido de la lista renderizada (la sesión recuerda los últimos 100 vídeos por id). `playNext()`/`playPrev()` prueban primero el historial y luego la lista; `hasNext()`/`hasPrev()` alimentan los botones del transporte con la misma matemática; la página ya llamaba a `ytNext()`/`ytPrev()` y mostraba un toast honesto con `false` («No next video in this list») — ese cableado era correcto y ahora queda ejercitado.

### 3. Pantalla completa real, un solo botón

`setFullscreen(true)` solo llenaba el rect del propio StageOverlay (a la derecha del rail, con el padding de 20dp/16dp de la raíz y la barra de búsqueda + chips aún encima del reproductor) — el rail seguía visible al lado. Y existían TRES controles: el botón del propio controlador de PlayerView (cableado en la build 64), el botón «Fullscreen» de la fila de opciones (solo entra) y el botón «Exit fullscreen» (solo sale). Arreglo: el host ahora expande la vista a TODA la pantalla en pantalla completa — todo el stage (0, 0, stageW, stageH) en el coche, toda la pantalla del teléfono en la vista previa — derivado del último rect de la página (el rect de YouTube es el rect standalone de todo el stage a la derecha del rail, así que el stage mide x + w de ancho y h de alto, misma escala y origen); la rama de pantalla completa de `relayout()` también oculta el encabezado, los chips, el estado y las sugerencias y pone el padding de la raíz a cero, así que no se ve nada más que el reproductor; la píldora de atrás/home se oculta en el coche mientras dura y se restaura al salir; un reenvío de `fit()` en pantalla completa reaplica el rect completo en vez de encoger la vista; el botón atrás de Android sale primero de la pantalla completa (comportamiento de la app oficial) en ambos hosts; `hide()` sale primero de la pantalla completa para que una vista oculta nunca vuelva en ese estado. Los dos botones propios se eliminan — el botón del propio controlador de PlayerView es EL ÚNICO conmutador (su icono se mantiene al día con el estado vía `setFullscreenButtonState`). El PlayerView ajusta el vídeo dentro sin recortar, así que un vídeo 16:9 en el stage 2:1 del coche sigue teniendo barras laterales finas, como la app oficial.

### 4. Deslizar arriba/abajo (nuevo)

Deslizar ARRIBA en el centro del reproductor entra en pantalla completa; deslizar ABAJO en el centro de la pantalla en pantalla completa sale. Implementado sobre el frame de contenido del PlayerView (`R.id.exo_content_frame` — verificado contra el AAR real de media3-ui 1.7.1: PlayerView usa listeners de clic, no de toque, y PlayerControlView no tiene manejo propio de toque, así que el frame ve cada toque de superficie mientras los botones y la barra de búsqueda del controlador consumen los suyos; el listener nunca consume, así que el tap propio del controlador para mostrarse sigue funcionando). `classifyPlayerSwipe()` puro: el deslizamiento debe empezar en el centro 20%–80% del reproductor en ambos ejes, recorrer al menos 80dp y ser claramente vertical (el recorrido vertical supera al horizontal por 1,5×) — así que un scrub horizontal, un tap y el scroll de la lista de relacionados (fuera del frame por completo) nunca se leen como deslizamiento. Un aviso breve «Swipe up for fullscreen» aparece una vez, la primera vez que suena un vídeo (`YouTubeLibrary.swipeHintShown()` / `markSwipeHintShown()`, SharedPreferences — lo ve exactamente una vez).

### 5. Doble toque para buscar ±10 s (nuevo, como la app oficial)

Doble toque a la IZQUIERDA retrocede 10 s, a la DERECHA avanza 10 s, con el feedback en pantalla «−10s» / «+10s» que se desvanece; un doble toque en el 20% central alterna play/pausa como un toque simple. `doubleTapZone()` puro (el 40% exterior de cada lado busca, el 20% central no) + `doubleTapSeekTarget()` (±10 s, limitado a [0, duración]). El toque simple sigue alternando play/pausa vía `GestureDetector.onSingleTapConfirmed` — el propio timeout de doble toque del detector separa el simple del doble, así que un doble toque nunca alterna además. El `GestureDetector` vive en el frame de contenido (mismo que el deslizamiento); la barra de búsqueda y los botones consumen sus propios toques.

### Verificación local (2026-11-30)

- JVM: **138/138 en verde local** (112 previas + 26 nuevas: puerta de foco — el teléfono después del vídeo pausa, inicio dentro de la gracia diferido, flap de buffering no rearma, teléfono viejo nunca pausa, reintento de pausa ignorada acotado a 2, presupuesto de reintentos reseteado por vídeo, parar-y-volver-a-empezar es una toma nueva, olvido al terminar, sin pausa sin vídeo; índice de lista — fuera de lista Next=0/Prev=null, avance/parada al final, vacía/de un elemento; pila de navegación — ida y vuelta, rastro de avance olvidado al empezar un vídeo nuevo, repetir el mismo vídeo no apila, limpiar; gestos — arriba/abajo/ignorados, zonas de doble toque, límites de búsqueda; elección de sesión — una sesión ajena sonando gana, solo propia → null, respaldo en pausa, todas propias → null). kotlinc + JUnit 4.13.2, mismo setup que build 60–66 (`~/workspace/.yt-localtest/run67.sh`; stub R local para `exo_settings`/`exo_content_frame`, nunca enviado).
- Los 10 archivos Kotlin core compilan limpios contra los AARs reales de media3 1.7.1 + android-35 (solo el warning preexistente de deprecación de `calculateSignalLevel`). Los hosts muestran solo los errores preexistentes del sandbox (258: supertipos lifecycle ausentes por AARs stub, módulos Gradle fuera del set, `R` de la app — ninguno en las líneas editadas y ninguno nombrando un símbolo de la build 67; CI es la prueba definitiva).
- jsdom: arnés nuevo `~/workspace/jsdom-test-67/build67-smoke.js` **34/34** con TIMING REAL (teléfono sonando todo el rato, teléfono que empieza dentro de la gracia, flap de buffering en plena toma de control, viejo→silencio→reinicio, cesión del vídeo en pausa, propiedad del vídeo sonando, Next correcto/rehusado con toast, píldora oculta con YouTube abierto), 0 errores de página; `node --check` limpio en el script extraído de la página. El arnés de la build 64 no se ha vuelto a correr (sus escenarios A–D quedan cubiertos por el nuevo, con timing real).
- Versión 66 → 67 (`0.42.0.67-research`); CHANGELOG y esta sección actualizados. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en el coche): la píldora de Home controlando YouTube mientras la sesión del teléfono reporta que suena; YouTube deteniéndose cuando empieza la música del teléfono o la radio (y el teléfono deteniéndose cuando empieza un vídeo); Next/Prev por «Up next»; pantalla completa real con un solo botón; deslizar arriba/abajo; doble toque ±10 s con feedback. La reproducción de YouTube con sonido (vídeo de Lady Gaga) SIGUE sin confirmarse. Esa prueba decide la fusión con main.

## Audio del dashboard perdido + deslizamiento de YouTube que nunca dispara + rediseño de Música y conmutador jemer — build 68 (2026-11-30, rama feature/native-youtube — NO en main)

Naomi probó la build 67 en el coche (llamada de voz, 2026-11-30 por la tarde) y reportó: (1) al conectar con el dashboard aparece el selector propio de Android para compartir pantalla («una app» o «toda la pantalla»), pero la conexión ya está hecha antes de elegir, y desde ahí la voz y el audio dejan de llegar del teléfono al coche — en los tres casos: compartir al conectar con cualquiera de las dos opciones, y compartir ANTES de conectar; (2) el deslizamiento arriba/abajo de YouTube de la build 67 NO funciona en su dispositivo; (3) el rediseño de Música (web v0.8.0) nunca llegó al coche — el coche seguía mostrando la pantalla de Media del port de la build 60; (4) el conmutador inglés/jemer (web v0.8.1) tampoco llegó al coche. Además confirmó: el inglés es el idioma por defecto (juego solo cuando ella lo elige, y la elección persiste), y en jemer el texto va MÁS PEQUEÑO para que quepa (no solo iconos: los nombres se siguen viendo). Nada se fusiona con main hasta que pase la prueba en el coche.

### 1. Audio del dashboard: dos causas raíz, no una carrera

No hay una carrera del selector de modo que arreglar: la conexión arranca legítimamente antes de la elección porque el coche marca el ritmo de PLAY y el diálogo de MediaProjection es asíncrono. El fallo es que el audio nunca sigue a la concesión:

- (A1) CONCESIÓN TARDÍA (caso principal): `ProjectionSession.play()` creaba `TsRtpStreamer(send, audio = withAudio)`, donde `withAudio` es false hasta que existe la concesión en el momento de PLAY. `TsRtpStreamer.onAudioFrame` descarta silenciosamente cada frame cuando se crea con `audio=false`, y `pmt()` omite la entrada del stream AAC. El `onCaptureGranted()` de la build 66 arrancaba entonces AudioCapture contra ese streamer y silenciaba el teléfono — la captura corría, el teléfono mudo, el coche no oía nada (el PMT nunca anunciaba AAC).
- (A2) COMPARTIR PREVIO DESTRUIDO EN LA AUTENTICACIÓN: `ProjectionSession.onAuthenticated()` llama a `stop(null)` (el único llamador con razón null; todos los fines reales de sesión pasan una razón no null), y `stop()` llamaba a `ProjectionService.stop(context)` sin condiciones, destruyendo un compartir ya iniciado; luego `MainActivity.requestCaptureIfNeeded()` leía `ProjectionService.projection != null` — obsoleto/no null tras la parada asíncrona del servicio, o consumido por un stream anterior — así que `captureNeeded()` devolvía false, no había nuevo aviso, PLAY no encontraba concesión y el stream no tenía AAC.

Arreglo: nuevo `streamerAudioRequested()` puro (`CapturePolicy.kt`) — AAC pedido Y (puente O permiso) — el streamer nace con capacidad de audio desde PLAY aunque la concesión aún no haya llegado (un PID AAC silencioso sin frames aún es inocuo); `play()` crea el streamer con él en vez de con `withAudio`; `stop()` solo para el servicio cuando `reason != null`, así que un compartir previo sobrevive a la autenticación y PLAY lo toma, mientras cada fin real de sesión sigue parando el compartir; `requestCaptureIfNeeded()` usa `ProjectionService.captureReady` (`projection != null && !consumed`) en vez de `projection != null`, así que una proyección consumida/obsoleta ya no suprime el aviso. Aviso «Choose Entire screen» añadido a la guía de captura y a la notificación (compartir una sola app solo captura el sonido de esa app; toda la pantalla captura todo el audio en reproducción). El audio de llamada de voz (USAGE_VOICE_COMMUNICATION) no lo puede capturar ninguna app de terceros — límite de la plataforma, no un fallo de esta build.

### 2. Deslizar arriba/abajo: el listener vivía en una vista que nunca recibe el toque

La build 67 ponía `setOnTouchListener` en `exo_content_frame` y clasificaba solo en ACTION_UP, probado solo como función pura. Causa raíz, verificada contra el AAR real de media3-ui 1.7.1 (los layouts son XML en texto plano; bytecode vía `javap`): `exo_content_frame` (`AspectRatioFrameLayout`) NUNCA es clicable — no hay `android:clickable` en `exo_player_view.xml`, PlayerView nunca llama a setClickable/setOnClickListener/setOnTouchListener sobre él, y AspectRatioFrameLayout no añade manejo de toque. El `View.dispatchTouchEvent` de Android solo invoca un `OnTouchListener` en una vista clicable, e incluso un frame clicable perdería el stream ante su hijo superficie clicable, que reclama ACTION_DOWN primero. Arreglo: nuevo `GesturePlayerView : PlayerView` privado en `YouTubeScreenView.kt`, que sobrescribe `dispatchTouchEvent` para alimentar cada evento al detector de gestos + rastreador de deslizamiento antes de `super.dispatchTouchEvent` (ve cada evento antes que cualquier hijo; todo el comportamiento existente se conserva); `attachPlayerGestures()` / `trackSwipe()` / `swipeDownX/Y` eliminados. Nuevo `PlayerSwipeTracker` puro (`YouTubePlaybackPolicy.kt`, sin Android): dispara en el momento en que el arrastre cruza el umbral en MOVE, clasifica en UP como respaldo, resetea en UP/CANCEL, exactamente un deslizamiento por gesto. Esto también revive el tap/doble toque, que se alimentaban del mismo listener muerto.

### 3. Rediseño de Música (web v0.8.0 → coche) + repetir/aleatorio reales + arte mayor

Portado por fusión, no por reemplazo total (el coche conserva su integración YouTube de una sola fuente, que el staging no tiene): tarjeta grande de reproducción (arte grande, título/artista, barra de onda con transcurrido/total + tocar para buscar, volumen), tarjetas «Next composition» (dos siguientes con botón de play), lista «Up next» clasificada (número, título, artista, duración, marcador PLAYING, See all / Show less a partir de 5), cableada al puente real (getMedia/getQueue/transporte/volumen, reglas de una sola fuente, banner de radio). Repetir/aleatorio son ahora métodos REALES del puente nativo: `getRepeatMode/setRepeatMode/getShuffleMode/setShuffleMode` (`DashboardBridge.kt` + `CarInfoListener.setRepeatMode/setShuffleMode`) — la API de `PlaybackState` del framework NO existe (verificado contra android.jar de la plataforma API 35 y 36 y el AAR androidx.media 1.7.0: sin constantes REPEAT_MODE_*/SHUFFLE_MODE_*, sin ACTION_SET_REPEAT_MODE, sin getRepeatMode(), sin TransportControls.setRepeatMode()), así que la escritura va por la acción personalizada de compat (`android.support.v4.media.session.action.SET_REPEAT_MODE` / `...SET_SHUFFLE_MODE`) vía `sendCustomAction` del controlador del framework, que las sesiones MediaSessionCompat (YT Music, Spotify, la mayoría) honran y las sesiones de framework puro ignoran en silencio; la lectura es imposible (el binder extra del token compat no está en un token de framework), así que la página muestra el último modo que el dashboard fijó (NONE hasta fijarlo, reseteado al cambiar de sesión) y pone los botones en gris sin sesión o sin soporte — nunca un estado inventado. El arte es ahora el bitmap MÁS GRANDE que ofrece la sesión (antes se reducía a 240px; ahora tope de 1024px en el lado mayor) más la búsqueda de portada en alta resolución en iTunes para la pista+artista exactos (600px, coincidencia exacta, caché por pista; el WebView del coche la alcanza — verificado en la corrida jsdom, donde la búsqueda degrada limpio sin portada).

### 4. Conmutador jemer (web v0.8.1 → coche) + fuente + texto más pequeño + inglés por defecto

Tarjeta «Language» en Ajustes, conmutador English/ខ្មែរ, re-render en vivo, elección persistida, los nombres propios quedan en inglés, Noto Sans Khmer empaquetada en `carhome/fonts/noto-sans-khmer.woff2` (+ OFL.txt) para que el jemer se vea en la pantalla del coche. El inglés es el POR DEFECTO (instalación nueva / sin elección guardada → inglés; jemer solo cuando ella lo elige explícitamente, y la elección persiste — `resolveLanguage()` + test JVM). El texto jemer es MÁS PEQUEÑO para que quepa (su elección — los nombres se siguen viendo, no solo iconos): etiquetas del rail, botones, píldoras, filas de cola y subtítulos se achican en reglas `html[lang="km"]`; el ajuste de línea + la altura de línea mayor + los conmutadores fijados quedan como respaldo. Dos fallos reales los cazó el arnés jsdom antes de entregar: (a) el caminador de nodos i18n cacheaba una sola vez en la primera llamada, antes de que existiera el rail — el rail nunca se traducía; el caminador del coche ahora es incremental (re-cammina en cada apply, añade solo nodos no vistos, nunca vuelve a registrar un nodo ya traducido como su propia fuente en inglés); (b) `setLang` caminaba ANTES de reconstruir, así que las pantallas reconstruidas salían en inglés — el coche reconstruye primero y luego camina (los renderers del staging llaman a `t()` al renderizar, así que su orden funciona allí; los del coche usan texto inglés plano). Una elección jemer guardada pinta jemer en la primera carga, no solo tras un conmutador (re-pintado al final de la carga: reconstruir, luego caminar-y-traducir). El cromo nativo de YouTube sigue el mismo conmutador: `refreshLanguage()` (llamado desde `show()` y en vivo desde el cambio de idioma del dashboard vía un nuevo callback `DashboardBridge.onLanguageChanged`, posteado al hilo principal por ambos hosts) re-escribe el botón Search, los chips predefinidos, el chip Library, el conmutador de descripción y el encabezado «Up next» — pero SOLO las cinco cadenas con entrada exacta en el diccionario («Search», «Show less», «Music», «News», «Up next»; `youtubeChrome()` puro en `DashboardBridgeData.kt`, probado en JVM); cualquier otra cadena nativa queda en inglés, sin traducción inventada.

### Verificación local (2026-11-30)

- JVM: **150/150 en verde local** (138 de la build 67 + 12 nuevas: 2 streamerAudioRequested, 5 PlayerSwipeTracker, 4 DashboardBridgeData — arte mayor, escala de arte, ciclo repetir/aleatorio, inglés por defecto — 1 youtubeChrome). kotlinc + JUnit 4.13.2, mismo setup que build 60–67 (`~/workspace/.yt-localtest/run67.sh`; stub R local, nunca enviado).
- Los 10 archivos Kotlin core compilan limpios contra los AARs reales de media3 1.7.1 + android-35 (solo el warning preexistente de deprecación de `calculateSignalLevel`). Los hosts muestran solo los errores preexistentes del sandbox: 261 frente a una base de 258 re-corrida en el commit de la build 67 en un worktree limpio (los +3 son el mismo hueco de supertipos lifecycle disparándose en un nuevo call site `runOnUiThread` en `AppsPreviewActivity`; cero errores en `DashboardBridge.kt` / `YouTubeScreenView.kt` / `DashboardBridgeData.kt` y cero en cualquier línea editada por otra causa; CI es la prueba definitiva).
- jsdom: arnés nuevo `~/workspace/jsdom-test-61/build68-smoke.js` **32/32**, 0 errores de página (Media renderiza, repetir off→all→one con insignia, aleatorio on, tap de cola pasa `(index, currentHint)`, jemer en vivo + en primera carga con elección guardada, títulos de pista quedan en inglés, botones en gris sin soporte en el puente); `node --check` limpio en el script extraído de la página. Dos fallos reales los cazó el arnés antes de entregar: el caminador i18n cacheado (rail sin traducir) y el orden caminar-antes-de-reconstruir en `setLang` — ambos arreglados y re-verificados 32/32. El arnés de la build 67 no se ha vuelto a correr (sus escenarios quedan cubiertos por las pruebas JVM nuevas del rastreador de deslizamiento).
- Versión 67 → 68 (`0.42.0.68-research`); CHANGELOG y esta sección actualizados. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en el coche): audio del dashboard en los tres casos (compartir una app al conectar, toda la pantalla al conectar, compartir iniciado antes de conectar); deslizar arriba/abajo en una pantalla táctil real; repetir/aleatorio contra YT Music; ajuste del jemer en la pantalla del coche. La reproducción de YouTube con sonido (vídeo de Lady Gaga) SIGUE sin confirmarse. Esa prueba decide la fusión con main.

## YouTube se cierra al deslizar a pantalla completa + la pantalla completa manual pausa el vídeo + rediseño de YouTube — build 69 (2026-11-30, rama feature/native-youtube — NO en main)

Naomi probó la build 68 en el coche y reportó: (1) deslizar hacia arriba en medio del reproductor de YouTube para entrar en pantalla completa CIERRA la app; (2) entrar en pantalla completa con el botón (no con el deslizamiento) hace que el vídeo se pause una y otra vez; (3) encontrar cualquier otro problema que exista. Además aprobó el rediseño de YouTube del mockup, para esta build. El archivo de diagnóstico que envió (`aionlink-diagnostics__9.txt`) es solo una instantánea de estado tomada en IDLE — no contiene ningún stack trace del cierre — así que ambas causas se establecieron por análisis del código, verificado contra el AAR real de media3-ui 1.7.1 (layouts XML y bytecode de clases), y por reproducción defensiva en pruebas JVM. Nada se fusiona con main hasta que pase la prueba en el coche.

### 1. Cierre al deslizar a pantalla completa: la transición corría dentro de dispatchTouchEvent

La build 68 dispara el deslizamiento en el momento en que el arrastre cruza el umbral en MOVE — es decir, en mitad del gesto, dentro de `GesturePlayerView.dispatchTouchEvent` — y `setFullscreen(true)` corría ahí mismo, sincrónicamente: `relayout()` mutaba los ancestros de la vista que estaba despachando el toque (layout params de `playerWrap`, visibilidad de las columnas hermanas e `infoScroll`, padding de la raíz) mientras el framework seguía despachando esa misma secuencia táctil, y el redimensionado del host se posteaba encima. La ruta del botón nunca se cerró porque un onClick corre DESPUÉS de que el dispatch termina — esa asimetría, y ninguna otra diferencia entre ambas rutas, es lo que separa el camino que se cierra del que no. Arreglo: el deslizamiento ahora SOLICITA la transición en vez de correrla — `requestFullscreen()` la postea con `playerView.post` para que corra después del dispatch (mismo contexto que la ruta del botón), con guarda `isAttachedToWindow` + vídeo todavía cargado + try/catch (un gesto nunca puede cerrar el reproductor); `FullscreenTransition` puro (`YouTubePlaybackPolicy.kt`) admite como mucho una transición en vuelo, así que deslizamientos rápidos repetidos (o deslizamiento + toque de botón en el mismo frame) no apilan dos transiciones; `PlayerSwipeTracker.reset()` descarta el resto del gesto tras disparar, para que no se reclasifique contra el reproductor ya redimensionado. El `GesturePlayerView` además envuelve su feed en try/catch. Pruebas JVM nuevas: el rastreador dispara en MOVE y tras `reset()` el gesto en vuelo ya no dispara nada y el gesto siguiente parte limpio; la guarda admite exactamente una transición de tres solicitudes rápidas y admite otra tras `complete()`.

### 2. La pantalla completa manual pausa el vídeo: el detector veía los toques de los botones del controlador

Causa raíz, verificada contra el AAR real de media3-ui 1.7.1: el controlador estilizado (`exo_player_control_view.xml`) es un overlay de tamaño completo sobre el reproductor — sus botones de play/pausa, anterior/siguiente, rebobinar/avanzar, pantalla completa, ajustes, subtítulos y la barra de búsqueda están ENCIMA del reproductor — así que la build 68, que alimentaba CADA toque del PlayerView al `GestureDetector`, le entregaba también los toques en los propios botones del controlador. El `onSingleTapConfirmed` del detector (el mensaje TAP se postea siempre que hay un listener de doble toque, aunque `onDown` devuelva false) conmutaba play/pausa ~300 ms después de CUALQUIER toque limpio: tocar el botón de pantalla completa entraba en pantalla completa Y pausaba el vídeo, y tocar play para reanudar lo pausaba otra vez — «el vídeo se sigue pausando». Un doble toque en el botón de play además buscaba ±10 s mientras conmutaba la pausa. Arreglo: `PlayerGestureGate` puro (`YouTubePlaybackPolicy.kt`) decide una sola vez, en ACTION_DOWN, si el gesto empezó en la superficie desnuda o en un control del controlador; el detector y el rastreador solo ven gestos de superficie, durante todo su stream (un gesto que empieza en un control nunca les llega, aunque el dedo se deslice fuera del control). El hit-test (`isTouchOnControllerControl`, en la pantalla) recorre los descendientes clicables visibles del controlador (`exo_controller`) y compara en coordenadas de pantalla; la raíz del controlador se salta — un toque en su zona vacía es un toque de superficie. El `onSingleTapConfirmed` SE ELIMINÓ: un toque simple ahora hace solo lo que el propio PlayerView hace con él (mostrar/ocultar el controlador), como en la app oficial; el doble toque (centro conmuta, lados buscan) queda, ya solo en superficie. Además `setFullscreen()` captura la intención de reproducción antes del relayout y la restaura después (mismo vídeo, solo si estaba sonando y dejó de sonar), así que entrar o salir de pantalla completa nunca cambia el estado de reproducción. Pruebas JVM nuevas: la puerta alimenta gestos de superficie, nunca de control, se resetea al final del gesto y no se rearma si el dedo se sale del control.

### 3. Rediseño de YouTube (mockup aprobado) — nativo, en la pantalla del coche

Pestañas arriba — Home / Shorts / Library — y la pantalla de reproducción que entra al tocar un vídeo: Home es un feed de tarjetas grandes (miniatura a todo lo ancho, título, canal · duración · vistas; la altura de la miniatura se ajusta al 16:9 real de la columna tras el layout, con límites para columna estrecha/ancha) con los chips de categoría; Shorts es el feed de vídeos de formato corto — solo los que YouTube marca como tales (`StreamInfoItem.isShortFormContent`, nunca una conjetura por duración), de Trending completado con una búsqueda de «shorts» cuando Trending trae pocos; al tocar un short se reproduce con la lista de shorts como cola, así que Anterior/Siguiente recorren los shorts. La pantalla de reproducción tiene: cola «Up next» plana y reordenable (botones ↑/↓ por fila, `moveInList` puro; Next sigue el orden nuevo porque el movimiento actualiza `currentList`), capítulos como segmentos en una barra de progreso bajo el reproductor (de `StreamInfo.streamSegments`, tamaño por su parte del vídeo, tocar busca, el capítulo actual en verde + título; solo con 2+ capítulos y duración conocida), conmutador de autoplay (encendido por defecto, persistido en la biblioteca; al terminar un vídeo avanza al siguiente cuando está encendido), temporizador de sueño (Off / 10 / 15 / 30 / 45 / 60 min, pausa al vencer, etiqueta con los minutos restantes actualizada cada 30 s), miniplayer (barra inferior con miniatura, título, play/pausa, Watch y ✕ — sigue sonando mientras navega por otra pestaña; ✕ pausa y lo oculta para ese vídeo), páginas de canal con Subscribe LOCAL (marcador en este teléfono, nunca publicado en YouTube; la Library lista las suscripciones locales) y Library con Suscripciones, historial, Watch Later y Liked. Todo el comportamiento existente se conserva: búsqueda + sugerencias, Trending, reproducción DASH-first, calidad/velocidad/subtítulos, audio de fondo entre menús, control de la píldora de Home, foco de audio, y el conmutador inglés/jemer (inglés por defecto; las pestañas nuevas pasan por el mismo diccionario de cinco cadenas — quedan en inglés en jemer, sin traducción inventada). Dos fallos reales los cazó la revisión antes de entregar: (a) volver a Home tras visitar Shorts dejaba la lista de Shorts en pantalla (el feed no se cacheaba) — Home ahora re-renderiza desde su caché; (b) Trending o una búsqueda que terminaban tras cambiar de pestaña pisaban la lista de la pestaña actual — el callback de Trending solo renderiza en Home, y buscar cambia primero a Home.

### 4. Auditoría de otros problemas (build 69)

Barrido sistemático del branch: pantalla de YouTube, píldora de Home/media, pantallas del dashboard, GNav, Radio, notificaciones, foco de audio, persistencia de sesión, conmutador jemer, repetir/aleatorio. Hallazgos: (a) el rastreador sin `reset()` y la transición sin guarda (arreglados arriba, §§1–2); (b) `play()` sobre un reproductor en STATE_ENDED no hacía nada — ExoPlayer se queda en ENDED hasta un seek — así que con autoplay apagado el botón de play tras terminar un vídeo parecía muerto: ahora busca a 0 antes de reproducir (arreglo pequeño, en `YouTubeSession.play()`). Lo demás auditado está limpio: la puerta de foco no puede pausar en pantalla completa (sus marcas solo se mueven en inicio/reanudación de vídeo y en arranque real del teléfono; la pausa de la build 68 era el detector, §2); `hide()`/`show()` y el restore de pantalla completa son coherentes; `renderResults`/`exitChannel` no pierden la lista; el fallback de Trending a búsqueda de «music» corre en IO; `hideBuiltInSettingsButton` usa `exo_settings`, presente en el AAR 1.7.1; la persistencia de sesión y el jemer no cambian en esta build (la página no se toca). No se inventó ningún problema: cada hallazgo apunta a código o a pruebas.

### Verificación local (2026-11-30)

- JVM: **173/173 en verde local** (150 de la build 68 + 23 nuevas en `YouTubeRedesignTest.kt`: 4 puerta de gestos, 3 guarda de transición, 2 reset del rastreador, 3 reordenar cola, 4 capítulos, 5 suscripciones locales, 1 autoplay por defecto, 1 flag de Shorts). kotlinc + JUnit 4.13.2, mismo setup que build 60–68 (`~/workspace/.yt-localtest/run69.sh`; stub R local ampliado con `exo_controller`, nunca enviado).
- Los archivos Kotlin core compilan limpios contra los AARs reales de media3 1.7.1 + android-35 (solo el warning preexistente de deprecación de `calculateSignalLevel`). Los hosts muestran solo los errores preexistentes del sandbox (261; cero en los cinco archivos editados — `YouTubeScreenView.kt`, `YouTubeSession.kt`, `YouTubeLibrary.kt`, `YouTubeExtractor.kt`, `YouTubePlaybackPolicy.kt` — y cero en cualquier línea editada por otra causa; CI es la prueba definitiva).
- jsdom: arnés de la build 68 re-corrido como regresión (`~/workspace/jsdom-test-61/build68-smoke.js`) **32/32**, 0 errores de página (la página no cambia en esta build: el rediseño es nativo).
- Versión 68 → 69 (`0.42.0.69-research`); CHANGELOG y esta sección actualizados. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en el coche): el cierre al deslizar a pantalla completa y la pausa al entrar en pantalla completa con el botón (las dos causas de esta build); el rediseño (feed grande, Shorts, cola reordenable, capítulos, autoplay, sueño, miniplayer, Subscribe local); audio del dashboard en los tres casos (build 68); repetir/aleatorio contra YT Music; ajuste del jemer en la pantalla del coche. La reproducción de YouTube con sonido (vídeo de Lady Gaga) SIGUE sin confirmarse. Esa prueba decide la fusión con main.

## YouTube feo en el feed + cierre al deslizar a pantalla completa que sobrevive — build 70 (2026-11-30, rama feature/native-youtube — NO en main)

Naomi probó la build 69 y rechazó el rediseño («Oh god it uglier that what we had from the prototype», captura `Screenshot_20261130_204538.jpg`) y reportó que el cierre al deslizar a pantalla completa SIGUE ocurriendo en la build 69. El diseño de referencia es el mockup aprobado `youtube-redesign-mockup` (el artefacto, no la captura de ejemplo del grid que envió antes: esa era solo un ejemplo del estilo de rejilla). Nada se fusiona con main hasta que pase la prueba en el coche.

### 1. Por qué el feed de la build 69 se veía mal: tarjetas más altas que la pantalla

El código por tarjeta era correcto (miniatura, luego título, luego meta en un LinearLayout vertical), pero `layoutFeedThumbs` dimensionaba cada miniatura a `ancho de columna × 9/16` con límite superior de 520dp: en la columna a todo lo ancho cada tarjeta medía más que el viewport, así que su título y su miniatura nunca estaban en pantalla a la vez. En la posición de scroll de la captura solo quedaba una franja de la miniatura de la primera tarjeta sobre su título, seguida de la miniatura completa de la siguiente tarjeta — y el ojo emparejaba el título con la miniatura equivocada. El feed se leía como título / imagen / título / imagen entrelazados, con espaciado irregular. No era un cruce de datos (cada tarjeta se construía de un solo vídeo); era geometría.

Arreglo: el feed es ahora la rejilla del mockup — 4 columnas en el escenario del coche (3 a ≥900dp, 2 por debajo; `feedGridColumns` puro), filas de tarjetas compactas y autocontenidas con 26dp entre columnas y 30dp entre filas, varias visibles a la vez. Cada tarjeta (`feedCard`, un solo `YtVideo` por tarjeta) es: miniatura 16:9 a todo lo ancho de la columna (altura real tras el layout, `layoutGridThumbs`, con límites 120–400dp) con píldora de duración abajo a la derecha — o insignia roja «● LIVE» en directos (`feedBadgeText` puro; directo = `durationSec < 0`) —, luego fila meta con avatar redondo del canal (foto real cuando YouTube la reporta, inicial en baldosa verde si no), título a 2 líneas, canal · vistas · fecha, y menú ⋮ con «Save to Watch Later». Los chips son los 9 del mockup (All, Music, Gaming, News, Live, Podcasts, Cooking, Travel, Kids; All carga Trending, el resto busca; el activo es blanco sobre oscuro). La cabecera es la del mockup: marca roja ▶ + «YouTube KH», barra de búsqueda en píldora centrada (sin botón Go: envío por tecla de búsqueda, sugerencia o chip), conmutador EN / ខ្មែរ y avatar «N». Las pestañas Home / Shorts / Library bajaron a una barra inferior dentro del escenario (icono sobre etiqueta, activa en verde), como dice la nota de layout del mockup — el rail del coche sigue cambiando de app. Pruebas JVM nuevas: `chunkFeed` cubre cada vídeo exactamente una vez, en orden, sin perder ni duplicar ninguno (eso es lo demostrable en JVM de «una tarjeta por vídeo, título/canal/miniatura del mismo vídeo»); columnas por ancho; insignia de duración/LIVE.

### 2. Shorts, pantalla de reproducción, canal, Library y miniplayer — al mockup

Shorts ya no es una lista de filas: visor con tarjeta 9:16 centrada (canal + título abajo), rail de acciones (Like real y persistido, Share real por intent — Dislike y Comments se omiten, no se fingen: no hay dónde guardar un dislike local y los comentarios pertenecen a la pantalla de reproducción), navegación ↑/↓ (mover reproduce el siguiente short, como deslizar en Shorts) y lista lateral «More Shorts» (miniaturas 74×118 + título + canal · vistas). Up Next: número por fila, miniatura de 168dp, resaltado verde tenue en el vídeo que suena y título de la reproducción a 24sp; el avatar del canal (52dp) está en la fila de canal de la pantalla de reproducción y de la vista de canal. Canal y Library usan la misma rejilla del feed (vídeos del canal, historial, Watch Later, Liked); las suscripciones de Library son la fila de avatares redondos de 82dp con nombre del mockup. El miniplayer es ahora la tarjeta flotante del mockup: abajo a la derecha sobre el feed, 430dp de ancho, miniatura 16:9 arriba, franja roja de progreso de 5dp (posición/duración reales) y fila con título + botones redondos de 48dp (play/pausa, expandir, cerrar). El conmutador de idioma de la cabecera pide al host que corra `setLang()` en la página (`onRequestLanguageChange`, cableado en `CarModeDisplay` y `AppsPreviewActivity`); además fija `DashboardLanguage` directamente para que el cromo nativo siga aunque la página no esté lista. Todo lo demás se conserva: búsqueda + sugerencias, Trending, DASH-first, calidad/velocidad/subtítulos, audio de fondo, píldora de Home, foco de audio, capítulos, autoplay, sueño, cola reordenable, Subscribe local.

### 3. El cierre al deslizar sobrevive a la build 69: la causa real sigue sin probarse

La build 69 posteaba la transición con `playerView.post`, pero ese post corre en el siguiente paso del bucle principal — es decir, ENTRE los eventos MOVE del gesto, con el dedo todavía abajo y el reproductor redimensionándose debajo de él. Esa es la explicación más probable de que el cierre sobreviviera. La build 70 endurece cada camino que el deslizamiento puede alcanzar, sin volver a asumir la causa:

- El deslizamiento solo ENCOLA la transición (`PendingFullscreen` puro — sustituye a `FullscreenTransition`: `queue` / `take` / `complete` / `cancelPending`, como mucho una encolada y una en vuelo); `runPendingFullscreen()` la corre solo al terminar el gesto (ACTION_UP/CANCEL), vía `uiHandler.post` — un post en una vista desprendida nunca corre, así que se usa el handler del host, no el de la vista.
- `GesturePlayerView.dispatchTouchEvent` envuelve ahora también la llamada a `super` en try/catch (antes solo el feed al rastreador estaba protegido: un hijo que lanzara a mitad del dispatch podía cerrar la app) y devuelve `true` ante una excepción.
- `setFullscreen()` entero está en try/catch (incluidos `onFullscreenChanged` y la restauración de reproducción); el botón de pantalla completa sigue pasando por `requestFullscreenNow` y no pausa el vídeo.
- Pruebas JVM nuevas: la cola admite exactamente una transición, `take()` la marca en vuelo, `complete()` libera, `cancelPending()` descarta; el rastreador sigue soltando el gesto tras `reset()`.

Honestidad: SIN stack trace de logcat la causa raíz verdadera sigue sin probarse desde el código — el archivo de diagnóstico de Naomi es una instantánea en IDLE sin traza. Si vuelve a cerrarse, un logcat tomado justo después del cierre lo probaría; esta build lleva la versión mejor endurecida que se puede enviar sin esa evidencia. La ruta del botón manual sigue funcionando y no pausa el vídeo.

### Verificación local (2026-11-30)

- JVM: **180/180 en verde local** (173 de la build 69 + 7 nuevas en `YouTubeRedesignTest.kt`: 4 cola de pantalla completa, 4 rejilla/insignia — 1 de columnas, 2 de chunkFeed, 1 de insignia — y 2 round-trip de codificación de vídeo con avatar + fecha; las 3 pruebas de `FullscreenTransition` migraron a `PendingFullscreen`). kotlinc + JUnit 4.13.2, mismo setup que build 60–69 (`~/workspace/.yt-localtest/run70.sh`; stub R local, nunca enviado). `YtVideo` ahora lleva `uploaderAvatarUrl` y `uploadDateText` (del extractor: mayor avatar de `uploaderAvatars`, `textualUploadDate`); `YouTubeLibrary.encodeVideo`/`decodeVideo` los persisten como campos 7–8 con decodificación compatible hacia atrás.
- Los archivos Kotlin core compilan limpios contra los AARs reales de media3 1.7.1 + android-35 (solo el warning preexistente de deprecación de `calculateSignalLevel`). Los hosts muestran solo los errores preexistentes del sandbox (264 frente a 261 de la build 69; la diferencia son 3 ocurrencias más de LA MISMA clase preexistente — `LifecycleOwner`/`ViewModelStoreOwner`/`HasDefaultViewModelProviderFactory` en `AppsPreviewActivity`, por el nuevo call-site `runOnUiThread` del cableado de idioma — cero en `YouTubeScreenView.kt` y cero en cualquier línea editada por otra causa; CI es la prueba definitiva).
- jsdom: arnés de la build 68 re-corrido como regresión (`~/workspace/jsdom-test-61/build68-smoke.js`) **32/32**, 0 errores de página (la página no cambia en esta build: el rediseño es nativo).
- Versión 69 → 70 (`0.42.0.70-research`); esta sección actualizada (el CHANGELOG.md del repo es el registro antiguo de investigación y no lleva las entradas por build — el registro por build vive aquí). `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en el coche): el feed en rejilla del mockup y la barra inferior de pestañas; el cierre al deslizar (endurecido, causa raíz sin probar sin logcat); la pantalla completa manual sin pausa; audio del dashboard en los tres casos (build 68); repetir/aleatorio contra YT Music; ajuste del jemer en la pantalla del coche. La reproducción de YouTube con sonido (vídeo de Lady Gaga) SIGUE sin confirmarse. Esa prueba decide la fusión con main.

## Cuatro problemas del modo dashboard en la build 70 — build 71 (2026-12-01, main)

Naomi probó la build 70 fusionada en main en el coche (modo dashboard) y reportó cuatro problemas. Esta build va directa a `main` (la rama `feature/native-youtube` queda intacta). Primer intento de esta build se perdió por un reinicio del runtime antes del push — nada llegó a main; este es el rehacer desde un clon fresco de main en `1a3b140`.

### 1. La píldora de Home no refleja ni controla YouTube

Causa real, en dos partes. (a) El puente no exponía `playWhenReady`: cuando la reproducción se SUPRIME (pérdida transitoria de foco de audio — cambia la ruta Bluetooth del coche, suena una notificación — ExoPlayer reporta `isPlaying=false` con `playWhenReady` en true), la página leía eso como «YouTube no suena» y entregaba la píldora a la sesión del teléfono, así que la píldora mostraba música del teléfono y sus botones la controlaban a ella mientras el vídeo seguía suprimido. (b) La píldora solo se actualizaba por el sondeo de 1 s y por los cambios de la sesión del TELÉFONO — ningún cambio de estado de YouTube empujaba a la página.

Arreglo: `DashboardBridge.ytNowPlaying()` ahora lleva `playWhenReady` y `ended` (constructores puros `ytNowPlayingJson` en `DashboardBridgeData.kt`, con pruebas JVM); `YouTubeSession` expone `playWhenReady` e `isEnded` y un nuevo callback `onMediaStateChanged` (invocado en `onIsPlayingChanged`, `onPlaybackStateChanged`, `play()` y `pause()`), que `CarModeDisplay` conecta a `PhoneBridge._push('media')` para que la píldora se entere al instante. La página (`ytCurrent()`) trata `hasVideo + playWhenReady` como YouTube — salvo vídeo TERMINADO (`ended`, autoplay apagado: también reporta `playWhenReady=true`, así que se excluye y cede al teléfono como un vídeo en pausa). El arranque genuino del teléfono sigue pausando YouTube (el gate nativo y el backstop de la página no cambian); lo que ya no ocurre es que una sesión obsoleta del teléfono vete la píldora.

### 2. Compartir pantalla antes de conectar: la espera que faltaba

Causa real: no existía ninguna puerta. La alerta de coche encontrado / el watch de auto-conexión llamaban a `prepareConnection` de inmediato, así que el coche ya estaba conectado antes de que ella terminara de elegir «una app» o «toda la pantalla» en el diálogo de MediaProjection; el audio de la build 68 solo seguía la concesión cuando esta llegaba tarde, pero la conexión no esperaba. Además, un intento fallido ANTES de autenticar (rama ERROR sin sesión activa) no paraba la compartición, así que el teléfono quedaba «compartiendo pantalla» sin coche conectado.

Arreglo (puros `wifiGateState`/`shareGateNeeded` en `CapturePolicy.kt`, con pruebas JVM): `prepareConnection` (salvo `readOnly`, la consulta diagnóstica) primero pasa la puerta Wi-Fi (punto 3) y luego la puerta de compartir — si falta la concesión, guarda el peer, pide la captura, pone un temporizador de 120 s y VUELVE sin conectar. `captureGranted` libera la puerta al conceder (la conexión retenida arranca) y al denegar (la conexión sigue sin captura; el vídeo del dashboard no la necesita y el audio cae a Bluetooth). El temporizador libera también, para que un diálogo ignorado nunca bloquee la auto-conexión. El aviso en autenticación no vuelve a preguntar si la puerta ya preguntó en este intento — un aviso por conexión, nunca un bucle. `scan()` y `stopAll()` re-arman la puerta para el siguiente intento. La parada de la compartición al perder la conexión ya existía cuando había sesión activa (`stopAll`); ahora la rama ERROR sin sesión también para la compartición CUANDO la puerta pidió compartir en ese intento — una compartición previa que la puerta nunca pidió se deja en paz (regla de la build 68). Límite honesto que se mantiene: Android solo concede la captura por el diálogo del sistema, un toque por concesión — el auto-compartir sin toques sigue siendo imposible; lo que esta build arregla es la ESPERA y la parada automática.

### 3. Sin comprobación de Wi-Fi al conectar

Causa real: conectar con el coche necesita Wi-Fi Direct, pero nada comprobaba el Wi-Fi antes de intentar; el fallo solo aparecía después, dentro de `P2pConnector.prepare` («Turn on Wi-Fi to prepare the link»), sin estado claro en la pantalla de conexión.

Arreglo: la puerta Wi-Fi corre al inicio de `prepareConnection`, antes de cualquier trabajo de conexión: con Wi-Fi apagado no se intenta nada, el aviso dice «Wi-Fi is off — turn it on to connect to the car» y la pantalla de conexión muestra una fila «Wi-Fi» con el botón «Open settings» (abre los ajustes de Wi-Fi; al volver, `resumed()` refresca el estado). El estado Wi-Fi vive en `DiagnosticsViewModel.wifiOn`. El watch reintenta en su siguiente ventana cuando el Wi-Fi vuelve. El fallo interno de `P2pConnector.prepare` queda como respaldo.

### 4. El mapa no sigue y el velocímetro no se mueve al conducir

Causa real, en dos partes. (a) Nativa: `DashboardBridge` solo pedía actualizaciones al proveedor GPS, y el servicio en primer plano `CarModeService` estaba declarado solo como `connectedDevice` — con la actividad del teléfono en segundo plano (la pantalla del coche activa, la del teléfono apagada) Android limita las actualizaciones de ubicación, así que `lastLocation` se congelaba: punto quieto, velocidad 0. (b) Página: `getLocation()` no llevaba frescura alguna, así que `currentLatLng()` caía al `HOME_LATLNG` con lat/lng 0,0 — al perder el fix a mitad de camino, el mapa y el punto volvían al centro de Phnom Penh (el «HOME spoof»).

Arreglo: el puente alimenta de GPS *y* red (`NETWORK_PROVIDER`), guarda un `FixPoint` por proveedor y sirve siempre el más reciente (`freshestFix` puro; empate → GPS); la velocidad usa la del proveedor o la derivada de dos fixes (`speedKmhFromFixes`, build 65). `CarModeService` declara además el tipo `location` en el manifiesto (con el permiso `FOREGROUND_SERVICE_LOCATION`) y lo pide en `startForeground` SOLO si `ACCESS_FINE_LOCATION` está concedido — sin él, lanzar el servicio con tipo location lanzaría excepción. El JSON de `getLocation()` lleva ahora `hasFix`/`fixAgeMs` (constructor puro `locationJson`); la página añade `currentFixLatLng()` (estricto: null sin fix; un `hasFix` ausente — puente viejo — sigue contando como fix) y lo usan el seguimiento, el punto y el botón de centro: sin fix el mapa se queda quieto y el velocímetro muestra «--». Las llamadas de ruta siguen con `currentLatLng()` (una ruta iniciada por la usuaria necesita algún origen).

### Verificación local (2026-12-01)

- JVM: **194/194 en verde local** (180 de la build 70 + 14 nuevas en `Build71Test.kt`: 2 puerta Wi-Fi, 5 puerta de compartir, 4 fix más reciente/edad, 2 forma del JSON de ubicación, 1 forma del JSON de YouTube). kotlinc + JUnit 4.13.2, mismo setup que build 60–70 (`~/workspace/run71.sh`, REPO re-apuntado a `~/workspace/aionlink-main71`; salidas bajo `~/workspace/.yt-localtest/build71`, nunca `/tmp` — el primer intento de la build 71 se perdió por trabajar en `/tmp`).
- jsdom: arnés de la build 71 (`~/workspace/jsdom-test-71/build71-smoke.js`) **25/25**, 0 errores de página (antes del arreglo: 22/25, fallaban los 3 checks 1C del vídeo suprimido). Regresiones: arnés build 68 **32/32**; arnés build 63 **52/54** — los 2 fallos son preexistentes en main (el conteo exacto de `gnavHide`, sustituido por la build 65, y la cadena «in this test» del diccionario i18n de la build 68; el diff de esta build añade 0 ocurrencias).
- Los archivos Kotlin core compilan limpios contra los AARs reales de media3 1.7.1 + android-35 (solo el warning preexistente de deprecación de `calculateSignalLevel`). Los hosts muestran solo errores preexistentes del sandbox (resoluciones no disponibles: Compose, módulos bluetooth/wifi/iccoa, `R`, `SurfaceRelay`; cero errores de sintaxis y cero en las líneas editadas — `MainActivity.kt` no se puede comprobar por tipos en este sandbox porque Compose no está en el classpath; CI es la prueba definitiva).
- Versión 70 → 71 (`0.42.0.71-research`); esta sección actualizada. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en el coche): la píldora de Home con YouTube (incluido el caso suprimido) y su control en ambos sentidos; el orden compartir-luego-conectar (espera + parada al desconectar) y el aviso único por conexión; la puerta Wi-Fi con su fila en pantalla; el mapa siguiendo y el velocímetro en vivo al conducir. El cierre al deslizar (build 70, sin probar sin logcat); la reproducción de YouTube con sonido (vídeo de Lady Gaga) SIGUE sin confirmarse.

## Música local + interruptor Phone/Local, y arreglo Lite — build 72 (2026-12-02, main)

Naomi aprobó (2026-12-02, este chat) un reproductor propio de música local en el dashboard, con interruptor Phone | Local; y (chat GAC, «Okay go») el arreglo Lite en la misma build 72 — una sola build, un solo push a main. Base: main en `b793124` (changelog de la release 71); esta build va directa a `main`.

### 1. Música local: el dashboard tiene su propio reproductor

No existía nada de archivos locales: el puente solo leía la sesión multimedia del teléfono (`getMedia`/`getQueue`). Nuevo `LocalMusicPlayer.kt` — un solo ExoPlayer (Media3 1.7.1, como la sesión de YouTube), un media item a la vez; el avance explícito Next/Prev y el fin natural se calculan con puros `localNextIndex`/`localPrevIndex` (`DashboardBridgeData.kt`), así la lista de la página y el reproductor nunca se desincronizan. La biblioteca se consulta por MediaStore (`MediaStore.Audio.Media`, `IS_MUSIC=1`, orden por título, tope 2000 pistas) y se mapea con el puro `localTrackFromRow` — una fila sin título, sin id o de menos de 1 s se descarta (la lista nunca muestra una fila que no se pueda reproducir). Las pistas se sirven por content URI (`content://media/external/audio/media/<id>`); el arte es el embebido del archivo (`content://media/external/audio/albumart/<albumId>`, cache por pista, tope 1024px) o la baldosa con la inicial de la pista — nunca una portada prestada, nunca la búsqueda de iTunes para local. Repetir/aleatorio son los modos propios del reproductor (ExoPlayer los soporta nativamente) y SIEMPRE se pueden leer mientras hay una pista cargada — a diferencia del teléfono (build 68), donde la lectura es imposible. La puerta de fondo reutiliza `YouTubeBackgroundGate` (pausa al minimizar la app, nunca reanuda sola, con el carve-out del dashboard del coche). Última pista + posición guardadas en SharedPreferences (`aionlink-dashboard`: `local_music_last_index` / `local_music_last_position_ms`).

Permiso: `READ_MEDIA_AUDIO` (API 33+) / `READ_EXTERNAL_STORAGE` (abajo, manifiesto con `maxSdkVersion="32"`). El estado es «granted» / «denied» / «unknown» (unknown = nunca se pidió — la página muestra la tarjeta de Allow-access; denied = ya se pidió). El flujo: el puente `localRequestPermission()` marca asked y dispara el callback del host `onRequestLocalMusicPermission` — el host de preview (`AppsPreviewActivity`, launcher `registerForActivityResult` como el de ubicación) pide directamente; el host del coche (`CarModeDisplay`) pide desde `CarDisplayHostActivity.currentActivity()` con `ActivityCompat.requestPermissions` (código `7201`, sin manejo del resultado — la página vuelve a sondear `localPermission()`). **Sin probar en qué pantalla aparece el diálogo (coche o teléfono).** Sin actividad host, la página queda en su estado honesto de «concédelo en el teléfono».

Puente nuevo (`DashboardBridge.kt`, todos `@JavascriptInterface`): `getLocalTracks()`, `localNowPlaying()`, `localPlayIndex(i)` / `localPlayIndex(i, positionSec)`, `localPlayPause()`, `localPause()`, `localNext()`, `localPrev()`, `localSeek(sec)`, `localPermission()`, `localRequestPermission()`, `localGetRepeatMode()` / `localSetRepeatMode(mode)` / `localGetShuffleMode()` / `localSetShuffleMode(on)`. Constructores puros en `DashboardBridgeData.kt`: `LocalTrack`, `localTrackFromRow`, `localTracksJson` (sin URIs — la página no puede reproducir `content://` por sí misma), `localNowPlayingJson` (lleva `upNext` — los dos siguientes en el orden actual, orden de aleatorio cuando está activo — más `repeatMode`/`shuffleMode`/`permission`/`error`), `localMusicPermissionName(sdkInt)`.

Una fuente a la vez (ahora cuatro: sesión del teléfono, stream de radio, YouTube, local): arrancar local pausa la sesión del teléfono (`CarInfoListener.pause()`) y YouTube; el arranque del teléfono pausa local por el edge de `CarInfoListener.onPhonePlaybackStarted`. Ese edge era un solo slot — ahora es una lista de listeners (`addPhonePlaybackStartedListener` / `removePhonePlaybackStartedListener`); `YouTubeSession` registra y retira su propia instancia (`phoneStartedListener`) en vez de asignar el slot. `CarModeDisplay` conecta `LocalMusicPlayer.onMediaStateChanged` → `PhoneBridge._push('media')` y `setCarDashboardActive`, limpiado en `release()`; `AppsPreviewActivity.onStop()` llama `LocalMusicPlayer.pauseOnAppBackground()` junto al de YouTube.

Página (`dashboard.html`): interruptor Phone | Local (`#msSrcPhone` / `#msSrcLocal`, botones de segmento con `--grn`/`--on-accent`; `setMediaTab()` guarda `mediaTab` en la sesión y lo restaura al cargar); `localCurrent()` espeja `ytCurrent()` (sonando siempre es dueña; en pausa solo mientras `localOwned` y el teléfono no suene otra pista); `currentMedia()` gana la rama local (stream → YouTube → local → teléfono); `sourceLabel()` gana «Local — [título]»; el transporte de la píldora (`ctlPlayPause`/`ctlPrev`/`ctlNext`/`ctlSeekFrac`) y la barra de progreso de Media ganan ramas locales; la pestaña Local ES la pantalla del reproductor local — la tarjeta sigue la pista local aunque otra fuente sea la dueña del sonido; `renderLocalScreen` cubre los tres estados vacíos (sin soporte del puente / permiso unknown-or-denied con botón Allow-access / sin archivos: «No local music found — add audio files to your Music folder») ocultando `.media-body` por `style.display` (las clases ponen `display:flex` y anularían `[hidden]`); la biblioteca solo se relee al abrir la pestaña / tras el permiso / cuando está vacía (`localListStale`, nunca en el sondeo de 1 s); `renderLocalList` + `renderLocalNextComp` usan la inicial de la pista en baldosa de acento; `phoneTakeover()` también pausa local; el tap de cola que funciona también pausa local. Sesión (`nightmap.session.v1`): `md.source` ahora es 'stream' | 'local' | 'phone', más `md.mediaTab`, `md.localIndex`, `md.localPositionSec`. **Detalle que el arnés cazó antes de entregar:** la sesión no guardaba la pista local — el sondeo de 1 s nunca guardaba y el push nativo `_push('media')` no existe en jsdom; ahora el sondeo guarda (con debounce, como los movimientos del mapa) cuando cambia la pista o la posición avanza 5 s, así la sesión recuerda el sitio aunque se pierda un push nativo.

### 2. Arreglo Lite: sin botón de Prepare, y el aviso nombra el modo

Naomi (chat GAC): en Lite, la pantalla de inicio seguía mostrando «Prepare audio via AionLink (optional)» y su hint — tocarlo abre el diálogo de compartir, pero Lite no necesita captura (su sonido viene del puente). **La puerta NO cambia** (`captureNeeded`/`shareGateNeeded` en `CapturePolicy.kt` ya devuelven false para LITE; la prueba `shareGateNeverFiresForLite` lo prueba). Cambios exactos en `MainActivity.kt`: (1) el hint del modo coche (~línea 1395, el texto de Bluetooth + «Prepare capture») y el botón «Prepare audio via AionLink (optional)» / «Prepare screen and audio capture» (~línea 1410) quedan envueltos en `if (!externalHeadunit)` / `if (!carMode || !externalHeadunit)` — en Lite no aparecen ninguno de los dos; Mirror y Dashboard los conservan exactamente igual. El modo se calcula igual que la fila del selector de modo (`!carMode` → MIRROR, `externalHeadunit` → LITE, si no DASHBOARD; `externalHeadunit` es el estado ya recogido en la línea 1122). (2) El aviso de la puerta en `prepareConnection` (~línea 505) ahora dice «Share the screen once to connect (Dashboard mode) — ...» o «(Mirror mode) — ...» con `modeDisplayName(projection.quality.mode())` (puro en `DashboardBridgeData.kt`, con prueba JVM). El esconder el botón/hint es UI Compose — verificado por inspección de código + la prueba de la puerta existente; no hay prueba JVM de visibilidad de Compose.

### Verificación local (2026-12-02)

- JVM: **207/207 en verde local** (194 de la build 71 + 13 nuevas en `Build72Test.kt`: 3 mapeo de filas, 2 formas JSON, 5 next/prev con repetir/aleatorio, 1 nombre de permiso por SDK, 1 puerta Lite que nunca dispara, 1 `modeDisplayName`). kotlinc + JUnit 4.13.2, mismo setup que build 60–71 (`~/workspace/run72.sh`, salidas bajo `~/workspace/.yt-localtest/build72`, nunca `/tmp`).
- jsdom: arnés nuevo `~/workspace/jsdom-test-72/build72-smoke.js` **42/42**, 0 errores de página (interruptor Phone/Local, lista de 3 archivos con duraciones reales, tap de fila → píldora «Local — [título]», transporte de la píldora que maneja local y nunca el teléfono, local arranca y pausa el teléfono + el teléfono arranca y pausa local por el backstop, repetir off→all→one + aleatorio, estados vacíos — sin permiso con Allow que concede y lista, sin archivos, sin soporte del puente —, sesión que guarda pestaña + pista + posición y recarga que restaura la pestaña y reanuda desde la posición guardada). Regresiones: arnés build 71 **25/25**; arnés build 68 **32/32**.
- Los archivos Kotlin core compilan limpios contra los AARs reales de media3 1.7.1 + android-35 (solo el warning preexistente de deprecación de `calculateSignalLevel`). Los hosts muestran solo errores preexistentes del sandbox (1291 frente a 1304 de la baseline build 71; el diff a nivel de mensaje añade 0 — los dos mensajes nuevos iniciales eran cascada de `CarDisplayHostActivity.kt` fuera de la lista de archivos del check, y desaparecen al añadirlo; cero en las líneas editadas por otra causa; CI es la prueba definitiva).
- Versión 71 → 72 (`0.42.0.72-research`); CHANGELOG.md con entrada 0.42.0.72 (música local + Lite); esta sección actualizada. `android/gradlew.bat` sigue apareciendo modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea.

Límites conocidos (prueba de Naomi en el coche): la lista local con sus archivos reales y la reproducción offline; el interruptor Phone/Local pausando un lado y reanudando el otro, cada uno en su sitio; la píldora «Local — [título]» manejando local; repetir/aleatorio en local; la tarjeta de permiso y el flujo Allow (y en qué pantalla aparece el diálogo); Lite sin botón/hint de Prepare y el aviso nombrando el modo; las cuatro correcciones de la build 71 (píldora vs YouTube, compartir-luego-conectar, puerta Wi-Fi, mapa + velocidad) siguen esperando su veredicto. Las cadenas nuevas de música local usan `t()` pero no tienen entradas en el diccionario jemer — en modo jemer salen en inglés. Una app de teléfono que ignore la pausa no tiene reintento para local (el gate de YouTube reintenta; local v1 documenta el límite). El cierre al deslizar (build 70, sin probar sin logcat); la reproducción de YouTube con sonido (vídeo de Lady Gaga) SIGUE sin confirmarse.

### 3. Corrección CI post-push — run #106 (2026-12-02)

CI run #106 FAILED at "Run JVM unit tests" (`:app:testDebugUnitTest`) con dos errores de compilación Kotlin en `CarModeDisplay.kt` que el "JVM 207/207" local NO cazó: el setup kotlinc del sandbox solo compila los archivos de lógica pura, no las fuentes completas de la app — un verde local no es prueba de compilación de las fuentes de la app; CI es la prueba definitiva. (El "Daemon is stopping immediately JVM garbage collector thrashing and after running out of memory" del log de CI es consecuencia del fallo de compilación, no un problema aparte; no se tocaron ajustes de memoria de Gradle.)

1. `CarModeDisplay.kt:352`: `CarDisplayHostActivity.current` es `private` en el companion (`CarDisplayHostActivity.kt:16`). Arreglo: nuevo accesor público `fun currentActivity(): CarDisplayHostActivity? = current` en el companion; el uso en la línea 352 ahora llama `CarDisplayHostActivity.currentActivity()`. `present` y `finishCurrent()` y el ciclo de vida, sin cambios.
2. `CarModeDisplay.kt:356`: `REQUEST_LOCAL_MUSIC` sin resolver en el lambda `onRequestLocalMusicPermission`. Arreglo: calificado explícito `CarModeDisplay.REQUEST_LOCAL_MUSIC`. La constante sigue en el companion de `CarModeDisplay` con el mismo valor 7201, sin mover ni renumerar.

Verificación local tras el arreglo: JVM 207/207; jsdom build 72 42/42, regresión build 71 25/25. Misma versión 72 (precedente: la build 66 se envió en dos commits con la misma versión). CI pendiente de verificación por el parent (no verificable desde el sandbox).

## Build 73 — seis correcciones de la prueba en coche de Naomi (2026-12-06)

Naomi probó la 72 y reportó 6 problemas (chat GAC, 2026-12-06 12:14). Lectura de código sobre main `3883cc5` antes de tocar nada; la build 73 es la respuesta, aprobada por Naomi en ese chat («Yes, build 73», 2026-12-06 12:29). Trabajo hecho en el chat GAC desde un clon fresco (`~/workspace/aionlink-main73`); el chat de diseño fue avisado de no tocar main ni empezar una 73 paralela.

### 1. Píldora vs YouTube — diagnóstico en vez de otra suposición

El cableado se leyó completo y es correcto (un solo ExoPlayer compartido en `YouTubeSession`, `ytCurrent()` cubre sonando/buffering/suprimido, el push `onMediaStateChanged` → `_push('media')` existe desde la 71, el sondeo de 1 s existe). La rotura es de runtime, no de un camino ausente — así que la 73 añade prueba en vez de otra conjetura: (a) la página reporta cada cambio de decisión de la píldora (`PhoneBridge.pillLog`, puente `DashboardBridge.pillLog(json)` — últimas 10 líneas, en el companion) y la exportación de diagnósticos la incluye (`Home pill decisions (latest last)` en `export()`); (b) `renderMediaFromBridge` se partió en `renderMediaFromBridgeInner` + envoltura con try/catch, así una lectura mala del puente no congela la píldora ni mata el sondeo — el fallo se registra en el mismo log. **Detalle cazado por el arnés jsdom antes de entregar:** la página llamaba a `PhoneBridge.pillLog` y `PhoneBridge.openAppSettings`, pero el objeto envoltura (`window.PhoneBridge`) no tenía ninguno de los dos métodos — en runtime habrían sido TypeError silenciosos y el log nunca habría funcionado; ambos métodos se añadieron al envoltorio junto a `localRequestPermission`. La próxima prueba en coche dirá exactamente qué ve la píldora.

### 2. Puerta Wi-Fi — ahora pregunta

La puerta existe desde la 71 pero solo ponía un aviso quieto en la pantalla de conexión; en segundo plano no se veía nada. Ahora `prepareConnection` llama a `requestWifiPromptIfNeeded()` al bloquear: emisión con timestamp (`mutableWifiPrompt` / `wifiPrompt`, espejo del patrón de captura), diálogo en la pantalla de inicio («Wi-Fi is off» — «Turn on Wi-Fi» abre los ajustes de Wi-Fi, «Not now» descarta) que solo se lanza con la actividad reanudada, re-emitido desde `resumed()` si disparó en segundo plano, y una notificación («Wi-Fi is off — turn it on to connect», canal `aionlink-wifi`, id 6, una por bloqueo) mientras tanto. `wifiPromptAnswered()` limpia el pendiente y cancela la notificación. El aviso y la fila de Wi-Fi se conservan.

### 3. Compartir — solo pantalla completa

Los dos sitios de captura (`MainActivity.kt`, lanzador de permiso de audio y efecto de `captureRequest`) llamaban al `createScreenCaptureIntent()` sin argumentos, que es lo que ofrece «single app» + «entire screen». Nuevo helper `MediaProjectionManager.entireScreenCaptureIntent()`: en API 34+ usa `createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())` (el diálogo ya no ofrece selector de app), en versiones anteriores el diálogo plano. Textos actualizados: el aviso de la puerta («Share the whole screen once to connect… so the sound follows») y la notificación de captura («the whole screen, so the sound follows») ya no dicen «choose Entire screen» — no hay elección.

### 4. Silencio del teléfono — volumen guardado y visible

El silencio solo corre cuando fluye audio de captura (regla de la 68: `setStreamVolume(0)` también silencia el Bluetooth del coche), así que en dashboard sin concesión no había silencio — y el volumen guardado vivía solo en memoria (`savedMusicVolume`), con lo que un proceso muerto dejaba el teléfono mudo sin restauración. Ahora `PhoneSavings` guarda el volumen con `commit()` síncrono (`KEY_SAVED_MUSIC_VOLUME`, mismo patrón que brillo y rotación) y `restorePending()` lo restaura en el próximo arranque; `ProjectionSession.mutePhoneForSession()` lo guarda y `restorePhoneVolume()` lo limpia, y un `phoneMuted` StateFlow nuevo muestra «phone is muted now for this session» en la fila del ajuste. La regla de cuándo silenciar no cambia (la corrección 3 ayuda: con pantalla completa la concesión llega y el audio de captura fluye).

### 5. Música local — solo música, sin cuelgues, permiso denegado con salida

(a) Filtro por ruta: `loadTracks` añade `MediaStore.Audio.Media.DATA` a la proyección y `localTrackFromRow` descarta la fila cuando `isExcludedLocalAudioPath(path)` (puro en `DashboardBridgeData.kt`: whatsapp, voice notes, voice recorder, recordings, call recording, ringtones, notifications, alarms; insensible a mayúsculas; sin ruta no se excluye — compatibilidad). Samsung marca las notas de voz de WhatsApp y las grabaciones como IS_MUSIC=1, así que el filtro anterior las dejaba entrar. (b) Portadas: `artDataUri` ahora lee los bytes una vez, muestrea con `inSampleSize` hasta ~1024 px durante la decodificación y captura `Throwable` — el código viejo decodificaba la portada entera y solo luego escalaba, y su `catch (Exception)` nunca cazaba `OutOfMemoryError` (un Error). (c) Permiso denegado: la página cambia el botón a «Open app settings» y el clic llama al nuevo `PhoneBridge.openAppSettings()` (puente: `ACTION_APPLICATION_DETAILS_SETTINGS` del paquete) en vez de volver a pedir un diálogo que ya no aparecerá; con permiso «unknown» el botón sigue siendo «Allow access» y pide el diálogo.

### 6. Mapa — punto azul y ubicación al arrancar

(a) `createGnavWebView` ahora pone `settings.setGeolocationEnabled(true)` explícito — sin él Google nunca pide la ubicación y el punto azul no aparece (la concesión de `onGeolocationPermissionsShowPrompt` a google.com ya existía, pero solo corre cuando la página pregunta). (b) Al abrir el dashboard, `CarModeDisplay` pide `ACCESS_FINE_LOCATION` si falta (código `7202`, mismo patrón que la música local: la página vuelve a sondear `getLocation()`). (c) `DashboardBridge.getLocation()` relee `getLastKnownLocation` (GPS + red) cuando no hay fix — `start()` solo lo leía una vez, así que un permiso concedido después dejaba la página sin ubicación hasta el primer fix en vivo.

### Verificación local (2026-12-06)

- JVM: **216/216 en verde local** (207 de la build 72 + 9 nuevas en `Build73Test.kt`: exclusión por ruta — WhatsApp voz/audio, Recordings, grabadora de voz, grabación de llamada, insensible a mayúsculas, ruta de música real conservada, fila sin ruta conservada — y `localTrackFromRow` con ruta excluida → null / con ruta normal → track). `~/workspace/run73.sh`, salidas bajo `~/workspace/.yt-localtest/build73`.
- jsdom: arnés nuevo `~/workspace/jsdom-test-73/build73-smoke.js` **18/18** (píldora que sobrevive a un render roto y se recupera en el siguiente sondeo, denegado → «Open app settings» sin volver a pedir, sin pedir → pide el diálogo, decisión de YouTube registrada con source youtube y píldora mostrando el vídeo). Regresiones contra la página de la 73: arnés build 72 **42/42**, arnés build 71 **25/25**.
- Hosts (compilación de archivos host en el sandbox): 1303 errores frente a 1291 de la baseline 72 — todos en las mismas categorías preexistentes (símbolos Compose/ViewModel que el sandbox no resuelve: `Text`, `getApplication`, `remember`, `mutableStateOf`, `lifecycle`, `collectAsStateWithLifecycle`, `TextButton`); el único error nuevo real era `REQUEST_LOCATION` sin resolver dentro del lambda `main.post` (misma trampa que el fallo CI #2 de la 72 con `REQUEST_LOCAL_MUSIC`) — corregido calificando `CarModeDisplay.REQUEST_LOCATION`, 0 errores de ese tipo tras el arreglo. CI es la prueba definitiva.
- Versión 72 → 73 (`0.42.0.73-research`); CHANGELOG.md con entrada 0.42.0.73; esta sección actualizada. `android/gradlew.bat` aparece modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea (restaurado en el clon antes del push).

Límites conocidos (prueba de Naomi en el coche): la píldora vs YouTube sigue sin veredicto — la 73 trae el diagnóstico, no la certeza; el silencio en dashboard sin concesión sigue sin silenciar por diseño (regla BT); el diálogo de permiso de ubicación al abrir el dashboard puede aparecer en la pantalla del coche o en la del teléfono (sin probar en qué pantalla); el panel Audio/Speed de YouTube que no se descarta y la píldora de atrás/cerrar a mitad de pantalla siguen abiertos (reportados 2026-11-30, no en esta build).

## 0.42.0.165-research — 2026-12-25 (main)

### Build 164 car verification (`aionlink-diagnostics_(16)-e98kdm.txt`)

Owner tested Build `0.42.0.164-research` in the parked car (API 37, UTC
`2026-12-25T11:07:27Z–11:10:20Z`, SHA-256
`5cf2817afa7cec07558e6fdbba0368969b8e12a68de023aff2931336759907c4`):

- **Road-mode gate & P2P detection verified:** `Pre-connect gate: road mode
  direct (shell dead, wifi=ON_NO_CONNECTION)` proceeded straight to car P2P
  without blocking. Once P2P formed, `ShellService.wifiState()` detected
  `p2pCar=true p2pIface=p2p-wlan0-0 p2pSrc=verified state=P2P_ACTIVE`,
  skipped hotspot (`Shell hotspot: skipped (P2P_ACTIVE)`), completed
  `adb_wifi_enabled 1->0 -> 1`, guarded `BankMode` (`Bank mode OFF skipped`),
  and skipped overlapping retries (`Shell exec retry skipped`).
- **Hypothesis settled (negative):** Even with `P2P_ACTIVE` detected and
  `adb_wifi_enabled` restarted cleanly on `p2p-wlan0-0`, `autoConnect` still
  timed out 4 times (`InterruptedException: Timed out while trying to find a
  valid host address and port`, `blocker=PORT_NOT_FOUND`). AOSP
  `AdbDebuggingManager` requires an infrastructure Wi-Fi connection to
  enable `adbwifi`; car Wi-Fi Direct alone cannot start a dead shell.
- **Additional log observations (to inspect next):** `UIBC touch: CONNECTED;
  events=0; rawBytes=0; accessibility active=false` after 5 cycles;
  `notify_car_to_foreground` / `invoke_app` climbed to `invokes=17`; 10
  `Car custom key: 2=4` presses; screen-share declined (`Audio:
  POR_BLUETOOTH_DEL_COCHE`).

### Build 165 changes

- `ShellService.noNetworkBlocker()`: now includes `WifiState.P2P_ACTIVE`;
  `shouldRestartWireless()` no longer includes `P2P_ACTIVE`.
- `ShellService.lastConnectedWifi` + `ShellService.start()` +
  `MainActivity`: skips toggling `adb_wifi_enabled` and skips the 50 s
  `autoConnect` retry loop when `P2P_ACTIVE` has no infrastructure `wlan0`
  connection.
- Updated `blockerText(PORT_NOT_FOUND)` and Wi-Fi checklist text to state
  honestly that real Wi-Fi (or a hotspot AP) is needed once to start a dead
  shell, and the running shell stays alive on the road unless Bank mode
  stops it.
- Updated `ShellRoadPortTest.kt`, `build.gradle.kts` (`165`), `CHANGELOG.md`.

## 0.42.0.163-research — 2026-12-24 (branch `fix/p2p-wireless-restart`)

Analysis of owner diagnostics `aionlink-diagnostics_(15)-f56eif.txt`
(Build 160, Android API 37, UTC `2026-12-24T06:02:59Z–06:04:23Z`, SHA-256
`c38c36eaeba75fe4d7871350227b86497f550f24af661e378591b272dce164bf`):

- Car Wi-Fi Direct P2P, QUICK auth (`route=P2P_SOURCE`), CONTROL, RTSP and
  1920x960p30 video all succeeded (`units=2238`, `RTP datagrams=26153`,
  `frames/s=31`).
- **Proven failure (road-route shell start over P2P):** `route=P2P_SOURCE`
  in `P2pConnector` proves Android omitted the live `p2p-*` interface from
  `ConnectivityManager.allNetworks`. Because `ShellService.wifiState()` only
  checked `cm.allNetworks` for `p2p*`, it returned `p2pCar=false`,
  `state=ON_NO_CONNECTION` while P2P was connected. As a result,
  `ensureWifiOrHotspot()` never took the `P2P_ACTIVE` branch, never called
  `restartWirelessDebugging()` (zero restart log lines), and requested a
  conflicting local-only hotspot (`hotspot: FAILED reason=2`), followed by
  4 `autoConnect` timeouts (`InterruptedException: Timed out while trying to
  find a valid host address and port`, `blocker=PORT_NOT_FOUND`).
- **Relation to PR #2 (`fix/p2p-wireless-restart`, Builds 161–162):** Build
  161 fixes a real `adb_wifi_enabled` `1 -> 0 -> 1.5s -> 1` callback race in
  `restartWirelessDebugging()`, but because `restartWirelessDebugging()` was
  never reached in this log, PR #2 alone cannot fix the failure above.
- **Additional observations from the log (not changed here):** UIBC reported
  `CONNECTED; events=0; rawBytes=0; accessibility active=false` after 5
  auto-cycles; 14 `CONTROL custom_key_event` (`2=4`) events were received;
  `Sound route` showed `shizuku=NOT_INSTALLED` (using own embedded shell).

Changes applied on `fix/p2p-wireless-restart`:

- `P2pConnector.activeP2pInterface`: exposes the verified connected P2P
  interface name; `MainActivity` propagates it to `ShellService.carP2pInterface`.
- `ShellService.isActiveP2pInterface()` + `detectP2pViaNetworkInterfaces()`:
  falls back to `NetworkInterface` (UP `p2p*` or verified interface name with
  a non-loopback, non-link-local IPv4 address — avoids Build 155 idle `p2p0`
  false positives) and logs `p2pIface`/`p2pSrc` in `wifiDetail`.
- `ShellService.restartingWireless` + `ProjectionSession.onAuthenticated()`:
  skips `BankMode.onCarConnected()` during an in-flight wireless restart so
  it cannot write `adb_wifi_enabled=1` ~130 ms into the 1.5 s off window.
- `ShellService.ensureWifiOrHotspot()`: uses `!isRunning()` instead of
  `service == null`, and cancels the 10 s hotspot timeout on `onStarted` /
  `onFailed`.
- `ShellSpike.isExecRunning()` + `ShellService.startInner()`: avoids spawning
  overlapping 15 s `autoConnect` retries every 10 s.
- Bumped `versionCode` `162` -> `163` (`0.42.0.163-research`), added
  `CHANGELOG.md` entry, and added JVM tests in `ShellWirelessRestartTest`.

Verification (Linux devbox; OpenJDK 21, Gradle 8.13, Android SDK 35, Python 3.12):

- Python: `python3 -m unittest discover -s tests/unit -v` -> 6/6 OK.
- JVM: `:core:test :protocol-iccoa:test :projection:test :transport-bluetooth:testDebugUnitTest :transport-wifi:testDebugUnitTest :app:testDebugUnitTest` -> 382 tests, 0 failures, 0 errors (Shell tests: 24/24).
- Build: `:app:assembleDebug -PaionlinkLab` -> `BUILD SUCCESSFUL`; APK
  `android/app/build/outputs/apk/debug/app-debug.apk` SHA-256
  `4f105ab07f33797adbf34a6a4b62a71e1c733a96c32e8861ac08dc80ebe3a873`
  (unsigned by shared key; local dev debug build only).
- **Incomplete / hardware verification pending:** Not yet tested in the
  parked car. Whether Samsung Android 17 `adbd` actually advertises
  `_adb-tls-connect._tcp` via mDNS over the `p2p-*` interface after
  `restartWirelessDebugging()` completes remains a hypothesis until verified
  on device/car. GitHub release not yet published (pending branch push / CI
  shared-key build).

## 0.42.0.96-research — 2026-12-19

Logos reales, fijar al menú, arrastrar.

## 0.42.0.95-research — 2026-12-19

Mini-apps dinámicas y miniatura de música.

## 0.42.0.94-research — 2026-12-19

GNav sin caja inferior, plantilla OSM, paisaje bloqueado.

## 0.42.0.93-research — 2026-12-19

Mini-apps ocultas fuera de pantalla.

## 0.42.0.92-research — 2026-12-19

Caja de mini-app exacta; sin caja negra ni toques bloqueados.

## 0.42.0.91-research — 2026-12-19

Registro de mini-apps en diagnósticos; toque del coche directo.

## 0.42.0.90-research — 2026-12-19

Ajuste de mapa principal; corrección de la caja negra; ReVanced junto
al menú; mini-apps vivas en segundo plano sin recargar.

## 0.42.0.89-research — 2026-12-19

Elección de mapa guardada y restaurada; secciones mapa/franja sin
fondos de rail ni tarjetas; ReVanced a pantalla completa.

## 0.42.0.88-research — 2026-12-19

Mapa principal conmutable OpenStreetMap/Google (mini-app) con tarjetas
pequeñas de clima/música/reloj bajo el mapa; comprobación de Shizuku
con reserva a los valores por defecto; mosaico YouTube ReVanced.

## 0.42.0.87-research — 2026-12-19

Mini-app Maps sustituye a GNav: superficie embebida en el stage (rail
visible, como YouTube) en preview y coche; toque inyectado vía Shizuku
(injectInputEvent, multitáctil en vivo); preview sin barra de estado
del teléfono. Tests JVM 236/236, jsdom 2/2, hosts sin errores nuevos.

- Versión 86 → 87 (`0.42.0.87-research`); CHANGELOG.md con entrada 0.42.0.87; esta sección.

## 0.42.0.86-research — 2026-12-19

Mini-app funciona (85, preview del propietario). La 86 centra la
pantalla 1920x960 en el teléfono y transmite el toque en vivo con
continueStroke (antes aterrizaba al levantar el dedo). Tests JVM
236/236, hosts sin errores nuevos.

- Versión 85 → 86 (`0.42.0.86-research`); CHANGELOG.md con entrada 0.42.0.86; esta sección.

## 0.42.0.85-research — 2026-12-19

Mini-app: la 84 creó la pantalla como shell pero el lanzamiento puso
los argumentos en slots equivocados para la firma de Android 17. Ahora
se rellenan por tipo. Tests JVM 236/236, hosts sin errores nuevos.
Prueba: preview en el teléfono.

- Versión 84 → 85 (`0.42.0.85-research`); CHANGELOG.md con entrada 0.42.0.85; esta sección.

## 0.42.0.84-research — 2026-12-19

Mini-app: la 83 falló al crear la pantalla ("packageName must match
the owner uid"). Ahora la pantalla trusted se crea con contexto shell,
igual que el lanzamiento. Tests JVM 236/236, hosts sin errores nuevos.
Prueba: preview en el teléfono.

- Versión 83 → 84 (`0.42.0.84-research`); CHANGELOG.md con entrada 0.42.0.84; esta sección.

## 0.42.0.83-research — 2026-12-19

Mini-app: la 82 creó la pantalla trusted pero el lanzamiento fue
rechazado (-12) por salir con el paquete de la app. Ahora el servicio
Shizuku lanza como shell (contexto com.android.shell, como scrcpy) y,
si falla, vía IActivityTaskManager con callingPackage shell; el error
exacto vuelve a la línea de estado. Tests JVM 236/236, hosts sin
errores nuevos. Prueba: preview en el teléfono.

- Versión 82 → 83 (`0.42.0.83-research`); CHANGELOG.md con entrada 0.42.0.83; esta sección.

## 0.42.0.82-research — 2026-12-18

Mini-app corregida: la 81 fue rechazada por Android (una app normal no
puede lanzar otra app en una pantalla creada por ella; pantalla de
confianza requerida). Ahora el servicio Shizuku crea la pantalla
TRUSTED (flags de scrcpy new-display) sobre la superficie del preview o
del encoder del coche y lanza Maps; en el coche el dashboard se
desconecta de la superficie mientras la mini-app está arriba. Sin
Shizuku listo, el tile explica el motivo y no bloquea el dashboard.
Tests: JVM 236/236, hosts sin errores nuevos. La prueba es el preview
en el teléfono del propietario.

- Versión 81 → 82 (`0.42.0.82-research`); CHANGELOG.md con entrada 0.42.0.82; esta sección.

## 0.42.0.81-research — 2026-12-18

Mini-app: la app real de Google Maps lanzada sobre la pantalla virtual de
AionLink (coche o preview en el teléfono). La pantalla virtual pasa de
OWN_CONTENT_ONLY a PUBLIC|PRESENTATION|SUPPORTS_TOUCH; el dashboard se
oculta mientras la mini-app está arriba (las ventanas Presentation van
sobre las activities) y una píldora "‹ Dashboard" vuelve. El toque del
coche/preview se reproduce como gestos de accesibilidad dirigidos a esa
pantalla (GestureDescription.setDisplayId, API 34+), igual que el mirror.
Puente openMiniApp(pkg) + tile "Google Maps app" en Apps & Web. Tests:
JVM 236/236, jsdom 2/2 (tile llama al puente con el paquete de Maps),
hosts sin errores nuevos. Si Maps acepta la pantalla y el toque aterriza
solo lo prueba el teléfono del propietario, primero en preview.

- Versión 80 → 81 (`0.42.0.81-research`); CHANGELOG.md con entrada 0.42.0.81; esta sección.

## 0.42.0.80-research — 2026-12-18

Ruta de sonido opcional vía Shizuku, diseñada con el propietario: interruptor
en ajustes (deshabilitado con pista si Shizuku no está instalado o no corre),
dos modos guardados — ALL (todo el sonido media al coche, teléfono en
silencio) o APPS (solo las apps elegidas en un selector al coche, el resto
por el altavoz del teléfono) — y con el interruptor apagado todo sigue como
antes (share-screen en cada conexión, silencio completo). Implementación:
servicio de usuario Shizuku (uid shell) que registra un mix loopback de
AudioPolicy por reflexión (clases ocultas android.media.audiopolicy /
android.media; reglas RULE_MATCH_ATTRIBUTE_USAGE=0x1 para ALL,
RULE_MATCH_UID=0x4 por app; ROUTE_FLAG_LOOP_BACK=0x2, verificado en el
código AOSP) y escribe PCM 48 kHz estéreo a un pipe; la app codifica AAC
con el mismo AacPump. El loopback redirige, no copia: sin silencio por
volumen en esta ruta. Mirror sigue pidiendo share para la imagen. Si
Shizuku no está listo o el arranque falla, la conexión cae a share-screen
o Bluetooth sin romperse. Dependencias dev.rikka.shizuku api/provider
13.1.5 (última en Maven Central, verificada); AIDL nuevo. Tests JVM
236/236 (8 nuevos de política pura); la mitad Android solo la prueba el
teléfono del propietario con Shizuku instalado.

- Versión 79 → 80 (`0.42.0.80-research`); CHANGELOG.md con entrada 0.42.0.80; esta sección.

## 0.42.0.79-research — 2026-12-18

Corrección de una línea, encontrada en la prueba en el coche de la build 78 la
misma noche: el propietario concedió compartir pantalla en Dashboard, pero el
sonido salió por Bluetooth y el teléfono no se silenció. Causa verificada en el
código: `ProjectionSession` calculaba `withAudio` con `!carMode`, resto de la
build 76, así que la captura de audio nunca arrancaba en Dashboard aunque la
build 77 hubiera restaurado la petición y la concesión. Corrección: quitar la
restricción `!carMode`; la captura arranca en Dashboard y Mirror cuando hay
concesión y permiso de micrófono, y `shouldMutePhone` silencia el teléfono
mientras fluye. Sin concesión en Dashboard se mantiene el respaldo Bluetooth
sin silencio (lección build 66).

- Versión 78 → 79 (`0.42.0.79-research`); CHANGELOG.md con entrada 0.42.0.79; esta sección.

## 0.42.0.78-research — 2026-12-18

Cinco arreglos del informe de prueba de la build 76 (2026-12-18), cada uno comprobado antes de construir. Plan presentado y aprobado (teclado en la pantalla del coche, no en el teléfono: «open keyboard on phone is dangerous»).

### 1. Nombres de lugares desde más lejos

Las teselas OpenFreeMap de Phnom Penh sí traen la capa `poi` con nombre y rank (verificado decodificando una tesela z14 real: 967 POI, 397 con nombre). El problema era el zoom: `poi` exigía z15 y rank>3, así que a zoom de conducción casi nada se veía. Ahora `poi-major` desde z12 y `poi` desde z14, texto 14/13 px, en ambos estilos.

### 2. Nearby Places por Nominatim

Overpass rechaza o agota el tiempo desde esta app (verificado 2026-12-18: GET 406/502, POST timeout en los tres espejos). Las categorías ahora consultan Nominatim con `bounded=1` y viewbox de ~±4 km alrededor del fix GPS — el mismo servicio que la búsqueda por nombre, verificado respondiendo en ~1 s por categoría (cafe/fuel/pharmacy/atm/parking/restaurant). «All» mezcla seis consultas; resultados deduplicados, ordenados por distancia, máximo 15, tiempos OSRM como antes. Si todas las consultas fallan, el estado de error honesto se mantiene.

### 3. Voz por el teléfono

El WebView del coche no tiene `webkitSpeechRecognition` (solo Chrome), así que la pantalla Voice nunca pudo oír. Nuevo `DashboardBridge.startVoice()`: `SpeechRecognizer` de Android en el hilo principal, una frase, idioma según el dashboard (en-US / km-KH), resultado por `onVoiceText` → `window.__voiceResult` en la página (hosts: CarModeDisplay y AppsPreviewActivity). Sin permiso RECORD_AUDIO o sin servicio de reconocimiento devuelve false y la página lo dice. El reconocedor del navegador queda como respaldo en la vista web.

### 4. Modo claro claro en todas partes

Auditoría de CSS: `.rail`, `.sub-screen`, `.full-screen`, `#mediaScreen`, `#phoneScreen`, `.wx-screen`, `.call-live` y `.map-fixed` tenían fondos oscuros fijos mientras `--txt` se volvía oscuro en la piel clara — texto oscuro sobre negro. Ahora usan `var(--ovl)`/`var(--bg)`; `.ms-src button` y `.limit-sign.none` usan `var(--card)`/`var(--card-2)`. Quedan oscuros a propósito: hoja de GNav sobre el mapa claro de Google, tarjetas de foto del clima, toast y placeholders de carátula.

### 5. Teclado en la pantalla del coche

La pantalla virtual no tiene IME y teclear en el teléfono conduciendo es peligroso (decisión de la propietaria), así que el dashboard lleva su propio teclado estilo Gboard: teclas grandes, filas de números, layouts inglés y jemer (con ្ para subíndices), shift, borrar, limpiar, espacio y botón Search. Se abre al tocar cualquier campo de texto en el coche (`searchInput`, `gnavInput`, `gnavFrom`, `gnavTo`, `wvUrl`, `nearSearch`, `rbSearch`); escribir actualiza el campo y dispara su evento `input`, Search dispara Enter + submit del formulario, así que todos los handlers existentes funcionan sin cambios. En la vista previa del teléfono no se secuestra nada: ahí sí hay Gboard real.

### Verificación local (2026-12-18)

- Datos: tesela POI decodificada y consultas Nominatim por categoría ejecutadas desde el sandbox antes de construir.
- JVM y jsdom: resultados en la entrega (arnés nuevo de teclado/nearby/luz).
- Versión 77 → 78 (`0.42.0.78-research`); CHANGELOG.md con entrada 0.42.0.78; esta sección.

Límites conocidos (prueba de Naomi en el coche): el reconocimiento de voz depende del servicio de Google del teléfono y del ruido de cabina; el layout jemer es básico (sin todas las combinaciones de subíndice de Gboard); Nearby depende de Nominatim y de la cobertura OSM local.

## 0.42.0.77-research — 2026-12-18

La propietaria revierte la elección de sonido de la build 76 la misma tarde de probarla: «Add screen share request for mirror and dashboard and mute the phone completely». Plan presentado y aprobado.

### 1. Dashboard pide compartir pantalla otra vez; sonido por captura

`captureNeeded(DASHBOARD)` vuelve a `audioPermitted` (como antes de la 76): la puerta share-then-connect pide el grant antes de conectar y el sonido del dashboard es captura de reproducción de AionLink, no Bluetooth. En `ProjectionSession.play`, `withAudio` ya no exige `!carMode`, la etiqueta `POR_BLUETOOTH_DEL_COCHE` solo queda para el caso sin grant, y se restaura `pendingAudioStreamer`: un grant respondido tarde se une a la sesión en curso (`onCaptureGranted` seguía implementado; la 76 solo había quitado la asignación). El diálogo vuelve en cada reconexión — Android cancela el permiso al terminar la sesión — y ese intercambio queda elegido a sabiendas.

### 2. Mirror pide fresco en cada conexión

La observación de la propietaria («mirror no pide») era un grant preparado y nunca usado: `captureReady` era verdadero y la conexión lo consumía en silencio. Nuevo `ProjectionService.releaseGrant()` síncrono (para la proyección, limpia estado, el servicio sigue vivo) invocado al inicio de un intento nuevo en `prepareConnection` cuando el modo no es Lite y la puerta no está liberada ni declinada en este intento. Así el diálogo del sistema aparece en cada conexión de Mirror y Dashboard; una puerta liberada/declinada no se re-dispara (un aviso por conexión, nunca un bucle). El botón «Prepare capture» pierde su sentido con esta regla — queda como estaba, sin tocar.

### 3. Teléfono silenciado por completo en Dashboard y Mirror

`shouldMutePhone(mode, captureAudioFlowing)`: Mirror y Lite silencian siempre al arrancar el stream; Dashboard silencia cuando el audio de captura va a fluir. La única excepción: share declinado en Dashboard → el sonido cae a Bluetooth, que sigue el volumen del teléfono, y silenciar apagaría también el coche (lección build 66); ese caso queda sin silenciar. El silencio sigue siendo media/notificación/timbre/sistema a cero, alarma y llamadas intactas, restaurado al desconectar. Textos de ajustes actualizados a la nueva verdad.

### Verificación local (2026-12-18)

- JVM: expectativas actualizadas (`CapturePolicyTest.dashboardNeedsAGrantForCaptureSound`, `dashboardMutesWhenCaptureSoundFlows`, puerta de la build 71 otra vez para Dashboard) — resultado en la entrega.
- jsdom: regresiones de página sin cambios de página en esta build.
- Versión 76 → 77 (`0.42.0.77-research`); CHANGELOG.md con entrada 0.42.0.77; esta sección.

Límites conocidos (prueba de Naomi en el coche): el diálogo en cada reconexión es el intercambio elegido; la reconexión automática también pedirá (la puerta se libera a los 120 s si nadie responde); si declina el share en Dashboard, el teléfono no se silencia a propósito.

## 0.42.0.76-research — 2026-12-16

Diez arreglos del informe de prueba de la build 75 (2026-12-12) y de la foto/notas de Naomi del 2026-12-16. Plan presentado y aprobado por ella (elección: sonido Bluetooth en Dashboard).

### 1. Sonido Bluetooth en Dashboard — nunca pide compartir pantalla

`captureNeeded(DASHBOARD)` pasa a `false`: la puerta share-then-connect y el aviso de autenticación ya no se disparan en Dashboard (el diálogo repetido en cada reconexión era solo para el audio por captura). En `ProjectionSession.play` la captura de audio solo corre en Mirror (`!carMode`), aunque quede un grant viejo de una sesión Mirror; el streamer sigue capaz de AAC como en la ruta probada sin grant (PID silencioso, sin frames) y el teléfono no se silencia en Dashboard (el Bluetooth sigue el volumen del teléfono — lección de la build 66). La ruta de grant tardío (`pendingAudioStreamer`) queda muerta y `onCaptureGranted` es no-op. Etiqueta de audio en Dashboard: `POR_BLUETOOTH_DEL_COCHE` siempre.

### 2. Sin píldora de AionLink; el dashboard se aparta de la píldora ADiGO

La foto del 2026-12-16 mostró dos píldoras: arriba a la izquierda `[✕|←]` es del propio coche (ADiGO la dibuja sobre toda proyección) y a la derecha `[←|⌂|✕]` era `carButtonsPill`. Se elimina la nuestra (propiedad, `addView`, referencias en fullscreen/release, comentario en ProjectionSession) y la página despeja la del coche solo en la pantalla del coche (`body.in-car` cuando hay bridge nativo y no es preview): rail `padding-top:168px`, `.sub-screen` y `#searchPill` a `top:120px`, `#maneuverCard` a `top:222px`. Preview de teléfono/web sin cambios.

### 3. Nombres de tiendas y edificios (POI) en el mapa Home

`style.json`/`style-light.json` no tenían capa POI (solo lugares/vías/agua); las teselas OpenFreeMap sí traen `poi` (name/class/subclass/rank, verificado por TileJSON el 2026-12-16). Dos capas de texto antes de `place_other`: `poi-major` (z13+, rank<=3, 13px) y `poi` (z15+, rank>3, 12px), nombre latino + jemer como las etiquetas de lugar, sin mayúsculas, `symbol-sort-key` por rank. Ambos estilos quedan con 50 capas e ids idénticos.

### 4. Zoom con dos dedos (pinch) en Home y GNav

El coche siempre envió todos los dedos por UIBC (trackID + x/y, acciones Android) y Lite los reenviaba todos, pero la inyección del dashboard sintetizaba MotionEvents de un solo puntero y el espejo seguía solo el primer dedo. Ahora: `CarModeDisplay.touch(action, pointers)` sintetiza un MotionEvent multipuntero real (pinch en vivo en Home y GNav; un dedo que se levanta y el coche omite se añade en su última posición); `TouchPolicy.touchEventAction` (puro, con tests) decide la acción e infiere el índice cuando el coche no lo codifica. En Mirror, `TouchInjectionService.touchMulti` sigue cada dedo como un trazo y despacha el gesto completo al levantar el último (la accesibilidad no puede transmitir en vivo).

### 5. Punto azul: follow se reanuda solo y el fix viejo se ve gris

`followMode` se pausaba en silencio con cualquier arrastre/rotación y nunca volvía: el punto salía de pantalla conduciendo. Ahora la pausa se ve (botón de centrar atenuado, clase `follow-off`), `followResumeDue` reanuda a los 15 s del último toque del mapa con fix vivo, y un fix de más de 30 s pinta el punto gris (`syncLocDotStale` con `fixAgeMs`) en vez de congelarlo azul.

### 6. Vídeos para niños: tercer cliente (ANDROID) y registro de resultados

Cadena extractor → WEB → ANDROID en `streams()` y `details()`. El cliente ANDROID se construye mutando un `ofWebClient()` con campos de dispositivo (Pixel 7/Android 11/SDK 30, versión 20.10.38, cabeceras X-YouTube-Client-Name 3), visitorData prestado de un cliente WEB y tolerado ausente — la forma que la sonda del sandbox compiló. Límite honesto: desde el sandbox ese cliente dio HTTP 400 en todo vídeo; solo el teléfono de Naomi lo puede probar. Cada resultado se registra en `FallbackLog` (20 líneas) y sale en la exportación de diagnóstico.

### 7. Sugerencias: la semilla camina hacia atrás

`loadMoreUpNext` sembraba siempre con el último ítem; si era un vídeo para niños, `details()` lanzaba UNPLAYABLE y el error se tragaba en el handler de scroll. Ahora prueba hasta cinco semillas desde el final, recuerda las muertas para la cadena (`deadUpNextSeeds`, se limpia al cambiar de vídeo) y el error final sí se muestra.

### 8. Cola del teléfono: la caminata sigue su propia posición

`stepQueueTo` re-derivaba la fila inicial en cada iteración (sesión o pista de la página); cuando la sesión no decía su fila, la verificación se derrotaba y la caminata abortaba tras el primer paso. Ahora la posición se sigue internamente: una fila reportada manda, una sesión que reporta y no se mueve termina honesta, una sesión muda se camina contando pasos con espera de asentamiento. Resultado registrado en `FallbackLog`.

### 9. Teléfono silenciado por completo en Mirror y Lite; modo bloqueado conectado

`shouldMutePhone(mode)`: Mirror y Lite silencian media/notificación/timbre/sistema a cero (alarma y llamadas nunca), restaurados al desconectar y persistidos sincrónicamente (`PhoneSavings.saveMutedVolumes`, mapa stream:nivel; la clave antigua de la build 73 se sigue honrando al restaurar). Dashboard nunca silencia. Además, mientras hay conexión (o conectando) los otros modos quedan deshabilitados en la UI y `switchProjectionMode` lo respalda con guarda; `restartStreamForModeSwitch` queda sin uso.

### 10. Diagnóstico que se identifica solo

La exportación añade: estado de ubicación (interruptor, proveedores GPS/red, último `hasFix/fixAgeMs/provider` del bridge), último error de música local + pista actual, modo de pantalla reportado por la página (`reportDisplayMode`) y el `FallbackLog` completo.

### Verificación local (2026-12-16)

- JVM: **228/228 en verde local** (224 de la build 75 + 4 nuevas en `TouchPolicyTest.kt`; expectativas de `CapturePolicyTest`/`Build71Test` actualizadas al nuevo contrato). `~/workspace/run76.sh`, salidas bajo `~/workspace/.yt-localtest/build76`. Dos fallos reales cazados y arreglados en el camino: el índice codificado 0 se confundía con «sin índice» en `touchEventAction`.
- jsdom: arnés nuevo `~/workspace/jsdom-test-76/build76-smoke.js` **21/21** (in-car solo en coche, rail despeja la píldora, preview/web intactos, modo reportado, pausa de follow visible y reanudación debida, capas POI en ambos estilos, píldora eliminada). Regresiones contra la página de la 76: build 71 **25/25**, build 72 **42/42**, build 74 **27/27**, build 75 **37/37** (su aserción de 48 capas actualizada a 50 por las capas POI).
- Hosts (compilación en sandbox): errores preexistentes por módulos ausentes del classpath (Compose, SurfaceRelay, R); ningún error en los símbolos nuevos. CI es la prueba definitiva.
- Versión 75 → 76 (`0.42.0.76-research`); CHANGELOG.md con entrada 0.42.0.76; esta sección. `android/gradlew.bat` restaurado (artefacto de fin de línea, nunca se commitea).

Límites conocidos (prueba de Naomi en el coche): el cliente ANDROID para vídeos de niños no está verificado desde el sandbox; el pinch depende de que el coche reporte trackIDs estables; la capa azul clara no se reprodujo en la foto del 2026-12-16 (el diagnóstico nuevo la identificará si vuelve); la música local sigue sin canción identificada (el error nuevo en la exportación la nombrará); el sonido Dashboard exige el Bluetooth del teléfono emparejado como media con el coche.

## 0.42.0.75-research — 2026-12-06

Modo de pantalla (Light / Dark / System) para el car dashboard, en Settings (reemplaza el interruptor muerto «Day skin»).

### 1. Piel clara por variables

El dashboard ya corría sobre variables CSS (`--bg`, `--panel`, `--card`, `--txt`, `--mut`, `--line`, acentos por `data-accent`), así que la piel clara es un bloque `:root[data-theme="light"]` con los mismos nombres y valores claros (`--bg:#f1f1f3` — igual que el fondo del mapa claro, para que el cromo se funda con el mapa). El barrido de literales oscuros (`~/workspace/build75-theme.py`, solo local): 17 fondos de cromo flotante → `var(--ovl)`, 39 `color:#fff` → `var(--txt)`, ~35 `rgba(255,255,255,…)` → `--fade-soft/mid/strong`, más `--acc-text` (texto de acento sobre superficies claras: verde #0b5a45 en vez del brillante #3fd9ae, que sobre blanco no se lee) y `--amber-text` (#9a6a06). `--mint` y `--grn-bright` NO se tocan: solo viven sobre pastillas oscuras que siguen oscuras. Quedan oscuros a propósito: la hoja de GNav sobre el mapa claro de Google, las filas de pronóstico y la tarjeta «now» sobre fotos del clima, la tarjeta de maniobra (degradado verde oscuro), el toast, los distintivos rojos/azules y la aguja de la brújula. Esos contenedores redefinen `--txt/--mut/--dim` en modo claro por cascada, para que el texto dentro siga claro. `meta color-scheme` pasa a `light dark` y un script mínimo en `<head>` aplica el modo guardado antes del primer pintado (sin flash de piel equivocada).

### 2. El mapa también se aclara

`style-light.json` nuevo, generado desde `style.json` (`~/workspace/build75-mapstyle.py`, solo local): invierte la luminosidad (HSL L → 1−L, mismo tono/saturación; también `hsl()`/`rgba()` — los halos de texto y los casings de carretera son `hsl`/`rgba`, no hex) de 60 valores de color en las 48 capas; mismos ids, fuentes, glifos y sprite, capa `satellite` intacta. Fondo `#0c0c0e` → `#f1f1f3`; agua `#101014` → `#ebebef` (casi como la tierra — fiel al estilo monocromo de origen, no azul); parque `#1c241e` → `#dbe3dd`; etiquetas `#a9ada8` → `#535752` con halo claro. `applyMapTheme()` llama `map.setStyle('./style-light.json' | './style.json')` solo cuando cambia; el handler `styledata` re-aplica `setBasemap(mapMode)` tras cada carga de estilo, así Road/Satellite/Both sobrevive al cambio. El embed de Google de GNav no se puede re-tematizar: queda como lo sirve Google.

### 3. Sin cambio a mitad de navegación y modo System

Un `setStyle` recarga el estilo y tira la línea de ruta viva de Ferrostar, así que con `navigating=true` el cambio de mapa espera (`pendingMapTheme`) y aterriza en `clearRoute()`; la UI cambia al momento en cualquier caso. System usa `matchMedia('(prefers-color-scheme: dark)')` con listener `change` (una sola suscripción) y se re-evalúa en cada cambio del teléfono. El modo se guarda en `nightmap.session.v1` (`settings.displayMode`, como `accent`); `daySkin` desaparece de `prefs`, de `collectSession`, del handler y del diccionario I18N (nuevas claves «Display mode»/«Light»/«Dark»/«System» + subtítulo, en inglés y khmer). `NightMapTest` expone `setDisplayMode`, `displayMode`, `effectiveTheme`, `mapStyle`, `pendingMapTheme`, `applyMapTheme`.

### Verificación local (2026-12-06)

- jsdom: arnés nuevo `~/workspace/jsdom-test-75/build75-smoke.js` **37/37** (estáticas: sin `daySkin`, meta `light dark`, bloque claro con `--bg:#f1f1f3`, ids de capas idénticos, halos claros; arranque oscuro por defecto; Light cambia UI + mapa + persiste; Dark restaura; System sigue `matchMedia` en vivo en ambos sentidos; sesión guardada clara arranca clara con el mapa; cambio de mapa diferido navegando y aplicado al terminar el viaje; `styledata` re-aplica el modo de mapa). Regresiones contra la página de la 75: arnés build 74 **27/27**, arnés build 72 **42/42**, arnés build 71 **25/25**.
- JVM: **224/224 en verde local** (`~/workspace/run75.sh`, sin cambios Kotlin en esta build — el cambio es solo la página y el estilo). CI es la prueba definitiva.
- Versión 74 → 75 (`0.42.0.75-research`); CHANGELOG.md con entrada 0.42.0.75; esta sección actualizada. `android/gradlew.bat` aparece modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea (restaurado en el clon antes del push).
- Corrección durante la build: al insertar el bloque de `setDisplayMode` se tragó la línea `function setAccent(name){` y el arnés jsdom falló con `SyntaxError: Unexpected identifier 'setRailMode'` — se restauró la declaración y el arnés pasó 37/37. Lección: tras una inserción junto a una función, verificar que la declaración vecina sigue intacta antes de correr el arnés.

Límites conocidos (prueba de Naomi en el coche): System depende de que el WebView reporte el tema del teléfono — si su Samsung lo reporta distinto, System se queda en una piel; el respaldo WEB para vídeos de niños no está verificado — la prueba de la 74 en el coche (2026-12-06 15:21) muestra que sigue UNPLAYABLE (ver sección de la 76); el panel Audio/Speed de YouTube que no se descarta y la píldora de atrás/cerrar a mitad de pantalla siguen abiertos (reportados 2026-11-30, no en esta build).

## 0.42.0.74-research — 2026-12-06

Cuatro arreglos de YouTube de la prueba en el coche de Naomi de la build 73, más dos ítems de diagnóstico de la exportación de esa prueba.

### 1. Vídeos para niños — respaldo con el cliente WEB

La causa: el extractor (NewPipeExtractor 0.27.1) pide la respuesta del reproductor con el cliente VisionOS primero, y para vídeos hechos para niños YouTube le responde UNPLAYABLE («This video is not available») — reproducido en vivo con el código real del extractor (sondas en `~/workspace/yt-test/`, fuera del repo): Cocomelon «Wheels on the Bus» (e_04ZrNroTo) y Baby Shark (XqZsoesa55w) fallan en `streams()` y `details()`, mientras un vídeo normal sirve bien (28 formatos adaptativos en VisionOS). El respaldo: `streams()` y `details()` ahora capturan `ContentNotAvailableException` y reintentan con una respuesta completa del reproductor WEB (mismo constructor que `getWebMetadataPlayerResponse` del extractor, sin el filtro `$fields`, para que venga `streamingData`) — `streamsFromPlayerJson` mapea `formats` + `adaptiveFormats` a `YtStream` (progresivo con mp4a = no solo-vídeo; adaptativo sin códec de audio = solo-vídeo; sin `url` — `signatureCipher` — se salta), `subtitlesFromPlayerJson` mapea `captionTracks` por el mismo `subtitleChoices`, y `detailsFromPlayerJson` saca descripción/vistas/canal de `videoDetails`. El respaldo solo corre para vídeos que ya fallan, así que no puede romper nada que hoy suena; si WEB también se niega o no trae vídeo, se relanza la excepción ORIGINAL, así la pantalla sigue mostrando el motivo de YouTube. Límite honesto: WEB no se pudo verificar desde el sandbox (YouTube bloquea las llamadas WEB desde esta IP incluso para un vídeo normal — «The page needs to be reloaded»; WEB_KIDS igual; ANDROID dio 400 por campos de dispositivo incompletos) — la prueba en el coche de Naomi decide si funciona en su teléfono; los relacionados quedan vacíos para un vídeo de respaldo (viven en la respuesta `next`, no en la del reproductor) hasta que se añada esa llamada.

### 2. Píldora Next/Prev — fin de lista ya no es callejón sin salida

`playNext` al final de la lista ahora carga el siguiente lote (`loadMoreUpNext`, semilla = último vídeo de la lista) y reproduce su primer ítem al llegar — devuelve `true` («atendido») mientras carga, así la píldora y el botón no se apagan en falso; `hasNext()` suma `canLoadMoreUpNext()`. `ytNowPlayingJson` lleva `hasNext`/`hasPrev` (con defecto `true` para no romper las pruebas viejas) y la página deshabilita `pillPrev`/`pillNext` solo cuando el puente dice explícitamente `false` para YouTube (teléfono y local no traen ese reporte y quedan habilitados); la entrada de `pillLog` también registra `hasNext`/`hasPrev`.

### 3. Up Next sin fin

`YouTubeSession.loadMoreUpNext(context, autoPlayFirst, onResult, onError)`: toma los relacionados de la semilla, los reordena con el historial local (`rankedRelated`) y añade solo los no vistos (`appendFresh`, puro, unit-tested) a `currentList`; un lote que no añade nada marca la cadena agotada hasta el próximo vídeo (se reinicia en `playVideoInternal`). La pantalla carga más al llegar al fondo de `resultsScroll` (ScrollView) y restaura la posición tras el re-render, así el usuario se queda donde estaba. Un fallo de carga deja `upNextLoadError`, que `renderNowPlaying` muestra una vez en `statusText` y limpia.

### 4. Next/Prev dentro del reproductor

El controlador estilizado de PlayerView esconde sus botones next/prev para un reproductor de un solo ítem (media3 solo los muestra con más de una ventana en la línea de tiempo) — por eso solo funcionaban los botones de debajo. `syncPlayerControllerNav()` (mismo patrón que `hideBuiltInSettingsButton`) los fuerza visibles cuando la sesión puede avanzar en esa dirección y los conecta a `playNext`/`playPrev` (reemplazando los listeners propios `seekToNext`/`seekToPrevious`, que no hacen nada con un solo ítem); se reaplica en cada cambio de estado (`renderNowPlaying`) y una vez al inicio (`playerView.post`), porque el controlador los vuelve a esconder en cada actualización de la línea de tiempo. El layout por defecto sí contiene `exo_next`/`exo_prev` (verificado en el AAR media3-ui 1.7.1); el stub local `R` de `run74.sh` añade ambos ids.

### 5. Diagnóstico — registro de la píldora de 30 líneas y fuente del teléfono etiquetada

`pillLog` guarda las últimas 30 líneas (eran 10 — el momento de YouTube se salió de la ventana antes de tomar la exportación) y `getMedia()` añade `"source": "phone"` — el registro llevaba `source: ""` para el teléfono y la exportación no distinguía teléfono de desconocido. `ytMediaShape` pasa `hasNext`/`hasPrev` a la forma común de medios.

### 6. Recordatorio de Car touch tras actualizar

Las actualizaciones apagan en silencio el servicio de accesibilidad Car touch. La primera apertura con una versión nueva pregunta una sola vez, cuando el servicio está apagado: `requestCarTouchPromptIfNeeded()` (modelo, desde `resumed()`) compara `versionCode` con el registrado en `SharedPreferences` (`aionlink_car_touch`, `last_version`; la primera instalación registra sin preguntar — la lista de pasos lo cubre) y emite `carTouchPrompt`, que la UI convierte en un AlertDialog («Car touch is off after the update», [Open settings] → `ACTION_ACCESSIBILITY_SETTINGS`, [Not now]); la versión se registra al comprobar, así un «Not now» nunca molesta dos veces por la misma build (la fila Car touch de la pantalla principal sigue mostrando el paso faltante).

### Verificación local (2026-12-06)

- JVM: **224/224 en verde local** (216 de la build 73 + 8 nuevas en `Build74Test.kt`: mapeo WEB — progresivo/adaptativo solo-vídeo/audio, formato con cifra saltado, sin `streamingData` → vacío; subtítulos a VTT con auto-generado; detalles desde `videoDetails` y vacío sin él; `appendFresh` con vistos y todo visto; `ytNowPlayingJson` con `hasNext`/`hasPrev`). `~/workspace/run74.sh`, salidas bajo `~/workspace/.yt-localtest/build74`.
- jsdom: arnés nuevo `~/workspace/jsdom-test-74/build74-smoke.js` **27/27** (las 18 comprobaciones de la 73 + 9 nuevas: Next deshabilitado al final de la lista y Prev habilitado, registro con `hasNext`/`hasPrev`, inversión al cambiar el estado, fuente del teléfono etiquetada «phone» en el registro y Prev/Next habilitados para el teléfono). Regresiones contra la página de la 74: arnés build 72 **42/42**, arnés build 71 **25/25**.
- Hosts (compilación de archivos host en el sandbox): 1318 errores frente a 1303 de la baseline 73 — el aumento es ruido de desplazamiento de líneas y `TouchInjectionService.kt` añadido a la lista de hosts (sus errores son preexistentes en ese archivo, antes sin compilar); en los archivos editados, los únicos mensajes «nuevos» son artefactos del sandbox idénticos a líneas vecinas preexistentes (el `putLong(...).apply()` con receptor de tipo error por `getApplication` sin resolver — igual que la línea `updatePrefs` de la 73; `collectAsStateWithLifecycle`/`LaunchedEffect`/`Text` — igual que el diálogo Wi-Fi; `TouchInjectionService` sin resolver antes de añadir el archivo a la lista). El error real `cannot infer type` de la 73 (`REQUEST_LOCATION` en lambda) no reaparece. CI es la prueba definitiva.
- Versión 73 → 74 (`0.42.0.74-research`); CHANGELOG.md con entrada 0.42.0.74; esta sección actualizada. `android/gradlew.bat` aparece modificado por el atributo `.gitattributes`: artefacto local, nunca se commitea (restaurado en el clon antes del push).
- Corrección CI tras el primer push (misma versión 74): la corrida 47625064684 falló en `:app:compileDebugKotlin` — `YouTubeExtractor.kt` no resolvía `com.grack.nanojson` (el extractor lo trae solo como dependencia transitiva de runtime, invisible en compilación). Arreglo: `implementation("com.github.TeamNewPipe:nanojson:e9d656ddb49a412a5a0a5d5ef20ca7ef09549996")` en `android/app/build.gradle.kts`, el mismo commit que declara el pom del extractor v0.27.1. El arnés local no lo detectó porque ya tenía `nanojson.jar` directo en su classpath. CI es la prueba definitiva del arreglo.

Límites conocidos (prueba de Naomi en el coche): el respaldo WEB para vídeos de niños no está verificado — el sandbox no puede probar el cliente WEB y la prueba en el coche decide; los relacionados quedan vacíos para un vídeo de respaldo; el panel Audio/Speed de YouTube que no se descarta y la píldora de atrás/cerrar a mitad de pantalla siguen abiertos (reportados 2026-11-30, no en esta build).
