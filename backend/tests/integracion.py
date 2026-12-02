#!/usr/bin/env python3
"""Prueba los endpoints con MariaDB temporal y un lector simulado."""
import base64
import hashlib
import json
import os
from pathlib import Path
import socket
import subprocess
import tempfile
import time
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

BACKEND = Path(__file__).resolve().parents[1]


def esperar(comprobar):
    for _ in range(150):
        if comprobar():
            return
        time.sleep(0.1)
    raise RuntimeError("El servicio temporal no inició")


def probar(url, mysql, temporal):
    def api(accion, datos=None, *, token=None, params=None, status=200):
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        consulta = urlencode({"accion": accion, **(params or {})})
        cuerpo = None if datos is None else json.dumps(datos).encode()
        solicitud = Request(f"{url}?{consulta}", data=cuerpo, headers=headers)
        try:
            respuesta = urlopen(solicitud, timeout=5)
        except HTTPError as error:
            respuesta = error
        with respuesta:
            resultado = json.load(respuesta)
            assert respuesta.status == status, (accion, respuesta.status, status, resultado)
        return resultado

    def login(nombre, status=200):
        return api("sesion", {
            "email": f"{nombre}@example.test", "clave": "clave-prueba"
        }, status=status)

    sudo = login("sudo")
    assert sudo["sudo"] and sudo["administra"]
    sudo = sudo["token"]
    login("inactiva", status=403)
    admin_sin_departamento = login("admin")
    assert not admin_sin_departamento["administra"]
    usuario = login("persona")
    assert not usuario["administra"]
    usuario = usuario["token"]
    assert api("departamentos", token=usuario)["items"] == []

    depto = api("crear", {"nombre": "Laboratorio"}, token=sudo, status=201)["id"]
    otro = api("crear", {"nombre": "Taller"}, token=sudo, status=201)["id"]
    token_lector = "a" * 64
    token_otro = "b" * 64
    for lector, id_depto, clave in (("lab", depto, token_lector), ("taller", otro, token_otro)):
        mysql(f"INSERT INTO App_iot.lectores_departamento VALUES ('{lector}', {id_depto}, SHA2('{clave}', 256))")

    def asignar(id_depto, cuenta, rol, token, status=200):
        return api("asignar", {
            "departamento": id_depto, "email": f"{cuenta}@example.test", "rol": rol
        }, token=token, status=status)

    asignar(depto, "admin", 2, sudo)
    asignar(depto, "otra", 2, sudo, status=409)
    admin = login("admin")
    assert admin["administra"] and not admin["sudo"]
    admin = admin["token"]
    assert [i["id"] for i in api("departamentos", token=admin)["items"]] == [depto]
    assert len(api("departamentos", token=sudo)["items"]) == 2
    api("crear", {"nombre": "Ajeno"}, token=admin, status=403)
    api("baja", {"departamento": depto}, token=admin, status=403)
    api("miembros", token=admin, params={"departamento": otro}, status=403)
    asignar(depto, "otra", 2, admin, status=403)
    asignar(depto, "admin", 3, admin, status=403)
    asignar(depto, "persona", 3, admin)
    asignar(depto, "persona", 3, admin)
    asignar(depto, "otra", 3, admin)
    asignar(otro, "admin", 2, sudo)
    asignar(otro, "persona", 3, admin)
    assert len(api("departamentos", token=admin)["items"]) == 2
    miembros = api("miembros", params={"departamento": depto}, token=admin)["items"]
    assert {i["id"]: i["rol"] for i in miembros} == {2: 2, 3: 3, 4: 3}

    alcance = {"departamento": depto, "usuario": 3}
    fisico = {"identificador": "RFID-01", "nombre": "Llavero de prueba"}
    api("agregar_llavero", {**alcance, **fisico}, token=admin)
    api("agregar_llavero", {**alcance, **fisico}, token=admin)
    api("agregar_llavero", {**alcance, **fisico, "usuario": 4}, token=admin, status=409)
    api("agregar_llavero", {**alcance, **fisico, "departamento": otro}, token=admin)
    llaveros = api("llaveros", params=alcance, token=admin)["items"]
    assert len(llaveros) == 1
    cambio = {**alcance, "llavero": llaveros[0]["id"]}
    entrada = {"identificador": fisico["identificador"]}

    def permite(datos, lector=token_lector):
        return api("validar", datos, token=lector)["permitido"]

    api("validar", entrada, token=sudo, status=401)
    assert permite(entrada) and permite(entrada, token_otro)
    api("estado_llavero", {**cambio, "nivel": "general", "estado": 0}, token=admin, status=403)
    api("estado_llavero", {**cambio, "nivel": "departamento", "estado": 0}, token=admin)
    assert not permite(entrada) and permite(entrada, token_otro)
    api("estado_llavero", {**cambio, "nivel": "general", "estado": 0}, token=sudo)
    api("estado_llavero", {**cambio, "nivel": "departamento", "estado": 1}, token=admin)
    assert not permite(entrada) and not permite(entrada, token_otro)
    api("estado_llavero", {**cambio, "nivel": "general", "estado": 1}, token=sudo)
    assert permite(entrada)

    privada = temporal / "lector-fixture.pem"
    subprocess.run(["openssl", "ecparam", "-name", "prime256v1", "-genkey", "-noout",
                    "-out", privada], check=True)
    publica = subprocess.check_output([
        "openssl", "pkey", "-in", privada, "-pubout", "-outform", "DER"
    ])
    movil = api("llave_movil", {"clave_publica": base64.b64encode(publica).decode()}, token=usuario)
    assert movil["identificador"] == "movil:" + hashlib.sha256(publica).hexdigest()

    def lectura_nfc():
        desafio = api("desafio", {}, token=token_lector)["desafio"]
        firma = subprocess.check_output(
            ["openssl", "dgst", "-sha256", "-sign", privada], input=bytes.fromhex(desafio)
        )
        return {**movil, "desafio": desafio, "firma": firma.hex()}

    assert not permite(lectura_nfc())
    api("agregar_llavero", {**alcance, **movil, "nombre": "Teléfono"}, token=admin)
    assert not permite(movil)
    lectura = lectura_nfc()
    assert not permite(lectura, token_otro)
    assert not permite({**lectura, "firma": "00" * 32})
    assert permite(lectura)
    assert not permite(lectura)
    api("baja", {"departamento": depto}, token=sudo)
    assert not permite(lectura_nfc()) and not permite(entrada)
    assert permite(entrada, token_otro)
    api("cerrar", {}, token=admin)
    api("departamentos", token=admin, status=401)
    print("Integración correcta: permisos, restricciones, estados, baja y validación RFID y NFC simulada.")


def main():
    with tempfile.TemporaryDirectory(prefix="appiot-api-") as tmp:
        carpeta = Path(tmp)
        data = carpeta / "db"
        sock = carpeta / "mysql.sock"
        subprocess.run([
            "mariadb-install-db", "--no-defaults", f"--datadir={data}",
            "--auth-root-authentication-method=normal"
        ], check=True, capture_output=True)
        with (carpeta / "mariadb.log").open("w+") as log, subprocess.Popen([
            "mariadbd", "--no-defaults", f"--datadir={data}", f"--socket={sock}",
            f"--pid-file={carpeta / 'mariadb.pid'}", "--skip-networking"
        ], stdout=log, stderr=log) as servidor:
            def mysql(sql, check=True):
                return subprocess.run([
                    "mariadb", "--no-defaults", f"--socket={sock}", "-uroot"
                ], input=sql, text=True, check=check, capture_output=True)

            try:
                esperar(lambda: mysql("SELECT 1", check=False).returncode == 0)
                mysql((BACKEND / "tests/esquema_base.sql").read_text())
                preflight = (BACKEND / "migrations/preflight_departamentos.sql").read_text()
                assert not mysql("USE App_iot;\n" + preflight).stdout.strip()
                mysql("USE App_iot;\n" + (BACKEND / "migrations/001_departamentos.sql").read_text())
                with socket.socket() as reserva:
                    reserva.bind(("127.0.0.1", 0))
                    puerto = reserva.getsockname()[1]
                entorno = {**os.environ, "APPIOT_DSN": f"mysql:unix_socket={sock};dbname=App_iot;charset=utf8mb4",
                           "APPIOT_DB_USER": "root", "APPIOT_DB_PASSWORD": "", "APPIOT_LEGACY_PASSWORDS": "1"}
                servidor_http = subprocess.Popen(
                    ["php", "-S", f"127.0.0.1:{puerto}", "-t", BACKEND / "public"],
                    env=entorno, stdout=log, stderr=log
                )
                url = f"http://127.0.0.1:{puerto}/departamentos.php"

                def listo():
                    try:
                        with urlopen(url, timeout=1):
                            return True
                    except HTTPError:
                        return True
                    except URLError:
                        return False

                try:
                    esperar(listo)
                    probar(url, mysql, carpeta)
                finally:
                    servidor_http.terminate()
                    servidor_http.wait(timeout=10)
            except Exception:
                log.seek(0)
                print(log.read())
                raise
            finally:
                servidor.terminate()
                servidor.wait(timeout=10)


if __name__ == "__main__":
    main()
