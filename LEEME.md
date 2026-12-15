# AutoClic: auto-clic para Android

Toca la pantalla en el punto que elijas cada cierto tiempo (segundos, minutos u horas).

## Funciones
- **Intervalo libre**: cualquier número en segundos, minutos u horas (ej.: 30 minutos, 10 minutos, 45 segundos).
- **Acciones**: toque simple, doble toque, triple toque, mantener presionado (duración ajustable) y deslizar del punto 1 al punto 2.
- **Deslizar por dirección**: izquierda ← (pasar adelante), derecha → (volver), arriba ↑ (siguiente video), abajo ↓ (actualizar). Empieza en el círculo rojo.
- **Secuencia grabada**: graba tus propios toques y deslizamientos (con las pausas entre ellos) y los repite todos, en orden, en cada intervalo.
- **Variación aleatoria del tiempo** (± %): para que no sea siempre exacto.
- **Variación aleatoria de la posición** (± px): cada toque cae en un punto un poco distinto.
- **Límite de repeticiones**: se detiene solo después de N acciones.
- **Mantener la pantalla encendida** mientras funciona (con la pantalla apagada Android no deja tocar).
- **Panel flotante** que se puede mover, con cuenta regresiva y contador.

Requiere Android 7.0 o superior.

## Compilar
**Opción fácil:** abre la carpeta `AutoClic` en Android Studio, espera a que sincronice y usa
*Build → Build App Bundle(s) / APK(s) → Build APK(s)*. El APK queda en
`app/build/outputs/apk/debug/app-debug.apk`.

## Instalar y activar en el teléfono
1. Copia el APK al teléfono e instálalo (permite "instalar apps de origen desconocido").
2. Abre AutoClic y pulsa **Abrir ajustes de accesibilidad** → AutoClic → actívalo.
   - En **Android 13 o superior**, si la opción sale en gris ("Ajuste restringido"):
     ve a *Ajustes → Apps → AutoClic → ⋮ (arriba a la derecha) → Permitir ajustes restringidos*,
     y vuelve a intentarlo.
3. Vuelve a AutoClic, ajusta el intervalo y la acción, y pulsa **Guardar y mostrar panel flotante**.
4. Arrastra el círculo rojo **1** al lugar que quieres tocar (y el azul **2** si elegiste "Deslizar").
5. Pulsa **▶ Iniciar** en el panel. Para mover los círculos o cambiar algo, pulsa **■ Detener**.
   La **✕** cierra el panel.

## Grabar una secuencia
1. En la app elige **"Secuencia grabada"** y pulsa **Guardar y mostrar panel flotante**.
2. En el panel pulsa **● Grabar**. La pantalla se tiñe un poco de rojo.
3. Haz los toques y deslizamientos que quieras. Cada uno se guarda y además se ejecuta
   en la app de abajo, así puedes recorrer varias pantallas mientras grabas.
   Se guarda también cuánto esperaste entre un gesto y otro.
4. **↶ Quitar último** borra el último paso de la lista (no lo deshace en la app).
5. Pulsa **✓ Guardar**. Después, **▶ Iniciar** repite la secuencia completa cada intervalo.
   Si una secuencia dura más que el intervalo, el siguiente ciclo espera a que termine.

## Consejos
- Algunos teléfonos (Xiaomi, Huawei, Samsung…) cierran apps en segundo plano para ahorrar batería.
  Si se detiene sola, en *Ajustes → Batería* pon AutoClic como **"Sin restricciones"**.
- Si desactivas el servicio de accesibilidad, el panel desaparece y el temporizador se detiene.
- Revisa las normas de los juegos o apps donde la uses: algunas prohíben la automatización.
