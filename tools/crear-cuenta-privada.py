"""
Crea la cuenta de la zona privada de AutoClic (solo para el autor).

Pide usuario y contraseña SIN mostrarlos y guarda solo una huella (PBKDF2-HMAC-SHA256 con sal)
en %USERPROFILE%\\.autoclic\\owner.properties. Ese archivo no se sube a GitHub (.gitignore).
Al compilar, la huella se agrega a la app. Ni el usuario ni la contraseña quedan escritos en ningún lado.

Uso:  python tools/crear-cuenta-privada.py
"""
import base64, getpass, hashlib, os, secrets, sys

ITER = 210_000

def ask_password():
    """Pide la contraseña sin mostrarla; si algo falla, vuelve a preguntar (no se cierra)."""
    while True:
        pw = getpass.getpass("Contraseña (no se ve al escribir, termina con Enter): ")
        if len(pw) < 10:
            print(f"  Se recibieron {len(pw)} caracteres; se necesitan al menos 10. Inténtalo de nuevo.\n")
            continue
        if getpass.getpass("Repite la contraseña: ") != pw:
            print("  No coinciden. Inténtalo de nuevo.\n")
            continue
        return pw


def main():
    print("Zona privada de AutoClic: crea tu usuario y contraseña.")
    print("Escribe TODO aquí, dentro de este programa (no después en PowerShell).\n")
    while True:
        user = input("Usuario (se ve al escribir): ").strip().lower()
        if len(user) >= 3:
            break
        print("  El usuario debe tener al menos 3 letras.\n")
    pw = ask_password()
    salt = secrets.token_bytes(16)
    h = hashlib.pbkdf2_hmac("sha256", (user + "\0" + pw).encode("utf-8"), salt, ITER, 32)
    folder = os.path.join(os.path.expanduser("~"), ".autoclic")
    os.makedirs(folder, exist_ok=True)
    path = os.path.join(folder, "owner.properties")
    with open(path, "w", encoding="utf-8") as f:
        f.write("# Huella de la cuenta privada de AutoClic. NO es la clave. No subir a GitHub.\n")
        f.write(f"salt={base64.b64encode(salt).decode()}\n")
        f.write(f"hash={base64.b64encode(h).decode()}\n")
        f.write(f"iter={ITER}\n")
    print(f"\nListo. Huella guardada en {path}")
    print(f"Tu usuario es: {user}   (la contraseña no se guarda en ningún lado)")
    print("Avísale a Claude para compilar la nueva versión.")
    input("\nPulsa Enter para cerrar.")


if __name__ == "__main__":
    main()
