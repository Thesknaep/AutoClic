# AutoClic 2.8

Toques automáticos para Android, pensados para mantener activo un personaje en un juego
(por ejemplo, un servidor de GTA San Andreas) sin tocar el servidor.

Requiere **Android 8.0 o superior**.

## Lo que hace
- **Perfiles**: guarda varias configuraciones y las inicias con un toque (▶).
- **Anti-AFK**: en cada ciclo hace 1 o 2 acciones al azar:
  - 🚶 dar pasos con el joystick y volver al mismo lugar,
  - 🎥 girar la cámara,
  - 🔘 tocar un botón (ej. agacharse) y volver a tocarlo,
  - 💬 escribir uno de tus comandos en el chat (ej. `/anim 1`),
  - 📍 al final, caminar contra una esquina para quedar siempre en el mismo punto.
- **Toque, doble toque, mantener y deslizar** (↑ ↓ ← → o de un punto a otro).
- **Grabación**: repite lo que tú hagas, con varios dedos a la vez y con las pausas reales.
- **Vigila el juego**: se pausa si sales y sigue al volver; si el juego se cierra, lo reabre
  y repite tus toques de reconexión.
- **📡 Reconectar si el servidor te saca** (nuevo en 2.1): le muestras una vez cómo se ve
  la pantalla de desconexión (botón 📸 en el panel o una captura de la galería) y marcas
  la zona del mensaje. Cada 20 s compara la pantalla; si coincide dos veces seguidas,
  repite tus toques de reconexión (🔁). En Android 11+ no pide nada; en Android 10 o menor
  (Huawei P40 Lite) pide permiso de "grabar pantalla" al iniciar.
- **📱 Prepara tu teléfono** (nuevo en 2.1): lista con los ajustes de Xiaomi y Huawei para
  que no cierren la app (batería, inicio automático, ventanas en segundo plano, fijar en
  recientes) con botones que abren cada ajuste.
- **Notificación fija** mientras funciona, con botones ⏸ Pausar / ▶ Reanudar / ■ Detener.
- **Comprueba los ajustes** (nuevo en 2.2): revisa sola los que el sistema deja (accesibilidad,
  notificaciones, batería, inicio automático y ventanas en segundo plano en Xiaomi, bloqueo
  con clave). Si al volver de Ajustes no quedó activado, te dice qué revisar. Antes de
  iniciar avisa de lo que falta. Mientras funciona, si algo se desactiva, lo anota y avisa.
- **Historial** (🕘): qué hizo y cuándo (inicios, reconexiones, reaperturas, problemas).
- **Se reanuda sola** si el sistema cierra la app, y te avisa con una notificación si se detuvo.
- **Reintentos con espera creciente**: si no logra reconectar o reabrir 5 veces seguidas,
  para y te avisa en vez de insistir sin fin.
- **Cuida el teléfono**: pausa si la batería pasa de 45 °C y avisa si queda poca batería
  sin cargador o si la pantalla quedó bloqueada.
- **🧪 Probar todo**: en el panel, hace cada acción una vez y te dice cuál funcionó.
- **Actualizar desde el inicio** (nuevo en 2.8): al final de la pantalla de inicio hay un botón
  para buscar o instalar la última versión y el interruptor "Mantener siempre actualizada".
- **🔒 Zona privada** (nuevo en 2.7, ⚙️): perfiles que solo se ven con usuario y contraseña.
  Los creas tú en tu teléfono; se guardan cifrados (PBKDF2) y nunca están en el código ni en
  GitHub. Se cierra sola al salir de la app más de 1 minuto. Si la olvidas, solo se puede
  borrar la zona privada con sus perfiles.
- **Rutina: caminar en círculos y esperas al azar** (nuevo en 2.7): un paso puede girar el
  joystick en círculos, y cada espera puede ser "entre X e Y" para que no sea predecible.
- **📋 Rutina** (nuevo en 2.6): una lista de pasos en orden, cada uno con su espera. Ej.:
  esperar 5 min → escribir un código en el chat; esperar 30 min → moverse ← 3 s; esperar
  5 min → `/anim 3`. Pasos: 💬 escribir en el chat, 🕹️ moverse, 👆 tocar un botón (o
  mantenerlo) y ⏺️ reproducir una grabación. Se repite 1, 3, 10 veces o sin fin, con un tiempo
  límite opcional. Mientras espera sigue revisando desconexiones y reconecta.
- **Actualizaciones** (nuevo en 2.5): revisa GitHub cada 12 horas y al abrir la app. Si hay
  versión nueva, te avisa y con "Actualizar" la descarga, comprueba que esté firmada con la
  misma llave y la instala (Android puede pedir que confirmes). En ⚙️ → Actualizaciones puedes
  apagar los avisos o activar "Instalar solas" (solo cuando no hay un perfil funcionando).
- **Horario** (nuevo en 2.4): cada perfil puede funcionar solo entre ciertas horas y días
  (por ejemplo 18:00 a 03:00, de lunes a viernes). Fuera de horario descansa con el brillo al
  mínimo y vuelve solo.
- **Botón en los ajustes rápidos** (nuevo en 2.4): baja la cortina, toca ✏️ y agrega
  "AutoClic". Con un toque pausa o reanuda; si no está funcionando, abre la app.
- **Varias pantallas marcadas** (nuevo en 2.3), cada una con su acción: 🔁 Reconectar,
  ⛔ Detener y avisar (ej. baneo o expulsión) o 🔔 Solo avisar.
- **Exportar e importar perfiles** (nuevo en 2.3, ⚙️): un archivo con tus perfiles, círculos,
  grabaciones y pantallas marcadas, para pasarlos a otro teléfono o reinstalar.
- **Modo oscuro** (⚙️ → Tema: sistema, claro u oscuro).
- Los círculos se ajustan solos si cambia el tamaño o la orientación de la pantalla.
- **✋ Tomar control**: pausa unos minutos para que juegues tú; después sigue sola.
- Pantalla encendida, brillo al mínimo, tiempo variable para que no sea siempre exacto.

## Instalar
**Xiaomi (y otros con Google Play Protect):** instala desde el PC con USB:
1. Ajustes → Sobre el teléfono → toca 7 veces **Versión de OS**.
2. Ajustes → Ajustes adicionales → Opciones de desarrollador → activa **Depuración USB**
   e **Instalar vía USB**.
3. Conecta el teléfono, acepta el aviso y ejecuta:
   `adb install -r AutoClic-v2.8.apk`

**Huawei y teléfonos sin Play Protect:** copia el APK al teléfono e instálalo.

**¿Tenías la 2.3 o anterior?** Desde la 2.3.1 la app se firma con la llave propia del autor,
así que hay que desinstalar la versión vieja **una sola vez**:
1. En la versión vieja (2.3): ⚙️ → **Exportar perfiles**.
2. Desinstala AutoClic e instala la 2.3.1.
3. ⚙️ → **Importar perfiles**. De ahí en adelante, las actualizaciones se instalan encima.

Huella de la firma oficial (SHA-256):
`d2a066b16809a4e7c9c4f6757ee06051e46a88be0909ae59df793f04e6fac626`

## Primer uso
1. Abre AutoClic → **Activar permiso** → AutoClic → actívalo.
   Si sale en gris: Ajustes → Apps → AutoClic → ⋮ → **Permitir ajustes restringidos**.
2. Crea un perfil **Anti-AFK**, elige tu juego y las acciones que quieras.
3. Pulsa **Guardar e iniciar**. Se abre el juego con el panel y los círculos:
   arrastra cada círculo sobre su control (Joystick, Cámara, Botón, Chat).
4. Pulsa **▶ Iniciar**. El panel se vuelve una píldora con la cuenta regresiva,
   **✋** (tomar control) y **■** (detener).
5. En la pantalla principal toca **Prepara tu Xiaomi/Huawei** y completa la lista.
   Deja el teléfono cargando y sin bloqueo de pantalla.

## Uso responsable
Tus perfiles, grabaciones, capturas e historial nunca salen del teléfono. Desde la 2.5, AutoClic usa internet solo para buscar y descargar sus actualizaciones en GitHub (se puede apagar). Está pensada para tus propios
servidores o donde el anti-AFK esté permitido, y no intenta esconderse de sistemas
anti-trampas. Respeta las reglas de cada servidor.

---

Creado por **THESKNAEP**.
