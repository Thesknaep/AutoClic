# AutoClic 2.1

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
- **Notificación fija** mientras funciona, para que el sistema no la cierre.
- **✋ Tomar control**: pausa unos minutos para que juegues tú; después sigue sola.
- Pantalla encendida, brillo al mínimo, tiempo variable para que no sea siempre exacto.

## Instalar
**Xiaomi (y otros con Google Play Protect):** instala desde el PC con USB:
1. Ajustes → Sobre el teléfono → toca 7 veces **Versión de OS**.
2. Ajustes → Ajustes adicionales → Opciones de desarrollador → activa **Depuración USB**
   e **Instalar vía USB**.
3. Conecta el teléfono, acepta el aviso y ejecuta:
   `adb install -r AutoClic-v2.1.apk`

**Huawei y teléfonos sin Play Protect:** copia el APK al teléfono e instálalo.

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
