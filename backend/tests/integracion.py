#!/usr/bin/env python3
"""Prueba los endpoints con MariaDB temporal y un lector simulado."""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
import base64
import hashlib
import json
import os
from pathlib import Path
import signal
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
            esperados = status if isinstance(status, tuple) else (status,)
            assert respuesta.status in esperados, (accion, respuesta.status, status, resultado)
        return resultado

    def login(nombre, status=200):
        return api("sesion", {
            "email": f"{nombre}@example.test", "clave": "clave-prueba"
        }, status=status)

    sudo = login("sudo")
    assert sudo["sudo"] and sudo["administra"] and sudo["nombre_completo"] == "Sudo"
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

    def candidatos(id_depto, rol, token, buscar="", pagina=1, status=200):
        return api("candidatos", token=token, status=status, params={
            "departamento": id_depto, "rol": rol, "buscar": buscar, "pagina": pagina
        })

    def asignar_id(id_depto, cuenta, rol, token, cambiar=False, status=200):
        return api("asignar", {
            "departamento": id_depto, "usuario": cuenta, "rol": rol, "cambiar_rol": cambiar
        }, token=token, status=status)

    mysql("UPDATE App_iot.usuarios SET apellido = 'Pérez' WHERE id = 3")
    assert login("persona")["nombre_completo"] == "Persona Pérez"
    assert api("capacidades", token=usuario)["nombre_completo"] == "Persona Pérez"
    for termino in ("Persona", "Pérez", "persona@example.test", "Persona Pérez"):
        coincidencias = candidatos(depto, 3, admin, buscar=termino)["items"]
        assert [(i["id"], i["rol"], i["nombre_rol"]) for i in coincidencias] == [(3, 3, "Usuario")]
    assert not candidatos(depto, 3, admin, buscar="%")["items"]
    assert not candidatos(depto, 3, admin, buscar="Inactiva")["items"]
    assert [(i["id"], i["rol"]) for i in candidatos(depto, 2, sudo, buscar="Admin")["items"]] == [(2, 2)]
    assert candidatos(depto, 3, admin, buscar="Admin")["items"][0]["id"] == 2
    candidatos(depto, 2, admin, status=403)
    candidatos(depto, 3, usuario, status=403)
    asignar_id(depto, 3, 3, admin, status=409)
    asignar_id(depto, 3, 2, sudo, cambiar=True, status=409)
    asignar_id(depto, 2, 3, admin, cambiar=True, status=403)
    asignar_id(depto, 5, 3, admin, status=404)

    nuevo = api("crear", {"nombre": "Selector"}, token=sudo, status=201)["id"]
    candidatos(nuevo, 3, admin, status=403)
    assert candidatos(nuevo, 2, sudo, buscar="Admin")["items"][0]["rol"] is None
    asignar_id(nuevo, 2, 2, sudo)
    asignar_id(nuevo, 3, 3, admin)
    asignar_id(nuevo, 2, 3, sudo, cambiar=True)
    asignar_id(nuevo, 3, 2, sudo, cambiar=True)
    miembros_nuevo = api("miembros", params={"departamento": nuevo}, token=sudo)["items"]
    assert {i["id"]: i["rol"] for i in miembros_nuevo} == {2: 3, 3: 2}

    mysql("INSERT INTO App_iot.usuarios VALUES " + ",".join(
        f"({i},'pagina{i}@example.test','clave-prueba','Página {i}',NULL,1,NULL)" for i in range(100, 141)
    ))
    primera = candidatos(depto, 3, admin, buscar="pagina")
    segunda = candidatos(depto, 3, admin, buscar="pagina", pagina=2)
    assert primera["hay_mas"] and len(primera["items"]) == 40
    assert not segunda["hay_mas"] and len(segunda["items"]) == 1
    assert len({row["id"] for row in primera["items"] + segunda["items"]}) == 41

    alcance = {"departamento": depto, "usuario": 3}
    fisico = {"identificador": "RFID-01", "nombre": "Llavero de prueba"}
    api("agregar_llavero", {**alcance, **fisico}, token=sudo)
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

    destinos = api("destinos_llavero", token=admin, params=alcance)["items"]
    assert {d["id"] for d in destinos} == {depto}
    sin_acceso = api("crear", {"nombre": "Departamento no administrado"}, token=sudo, status=201)["id"]
    asignar(sin_acceso, "persona", 3, sudo)
    nuevo_fisico = {"nombre": "Registro por departamento", "identificador": "RFID-02"}
    api("registrar_llavero", {**alcance, **nuevo_fisico, "destinos": []}, token=admin, status=400)
    api("registrar_llavero", {**alcance, **nuevo_fisico, "destinos": [depto, otro]}, token=admin, status=400)
    api("registrar_llavero", {**alcance, **nuevo_fisico, "departamento": sin_acceso}, token=admin, status=403)
    api("registrar_llavero", {**alcance, **nuevo_fisico}, token=admin, status=403)
    registrado = api("crear_llavero", {**nuevo_fisico, "departamento": depto, "estado": 1},
                      token=admin, status=201)["id"]
    assert api("registrar_llavero", {**alcance, "llavero": registrado}, token=admin)["id"] == registrado
    nueva_lectura = {"identificador": nuevo_fisico["identificador"]}
    assert permite(nueva_lectura) and not permite(nueva_lectura, token_otro)
    alcance_otro = {**alcance, "departamento": otro}
    estado_local = next(i for i in api("llaveros", token=admin, params=alcance_otro)["items"] if i["id"] == registrado)
    assert estado_local["tiene_permiso"] == 0 and estado_local["especifico"] == 0
    api("estado_llavero", {**alcance_otro, "llavero": registrado, "nivel": "departamento", "estado": 1}, token=admin)
    assert permite(nueva_lectura, token_otro)
    api("estado_llavero", {**alcance, "usuario": 4, "llavero": registrado,
                           "nivel": "departamento", "estado": 1}, token=admin, status=404)
    assert any(i["id"] == registrado for i in api("inventario_llaveros", token=admin)["items"])
    libre = {"nombre": "Llavero en inventario", "identificador": "RFID-LIBRE"}
    api("crear_llavero", libre, token=admin, status=403)
    id_libre = api("crear_llavero", libre, token=sudo, status=201)["id"]
    sin_titular = api("inventario_llaveros", token=sudo, params={"sin_titular": 1})["items"]
    assert any(x["id"] == id_libre and x["titular"] is None for x in sin_titular)
    api("agregar_llavero", {**alcance, **libre}, token=admin, status=403)
    api("estado_general_llavero", {"llavero": id_libre, "estado": 0}, token=admin, status=403)
    for termino in ("Persona", "Pérez", "persona@example.test"):
        titulares = api("candidatos_titular", token=sudo, params={"buscar": termino})["items"]
        assert [(i["id"], i["email"]) for i in titulares] == [(3, "persona@example.test")]
    assert not api("candidatos_titular", token=sudo, params={"buscar": "Inactiva"})["items"]
    assert api("candidatos_titular", token=sudo, params={"buscar": "pagina"})["hay_mas"]
    api("candidatos_titular", token=admin, status=403)
    api("candidatos_titular", token=usuario, status=403)
    asignacion = {"llavero": id_libre, "usuario": 3, "titular_actual": None}
    api("titular_llavero", asignacion, token=admin, status=403)
    api("titular_llavero", {**asignacion, "usuario": 5}, token=sudo, status=404)
    api("titular_llavero", asignacion, token=sudo)
    api("titular_llavero", asignacion, token=sudo, status=409)
    assert any(i["id"] == id_libre for i in api(
        "inventario_llaveros", token=sudo, params={"buscar": "sona@exam"})["items"])
    assert not api("inventario_llaveros", token=sudo, params={"buscar": "%"})["items"]
    assert not api("inventario_llaveros", token=sudo, params={"buscar": "sin-coincidencia"})["items"]
    assert not permite({"identificador": libre["identificador"]})
    assert any(i["id"] == id_libre for i in api(
        "inventario_llaveros", token=sudo, params={"correo": "persona@example.test"})["items"])
    solo_usuario = api("crear_llavero", {"nombre": "Alta de usuario", "identificador": "RFID-ALTA",
                      "correo": "persona@example.test"}, token=sudo, status=201)["id"]
    assert not permite({"identificador": "RFID-ALTA"})
    assert next(i for i in api("llaveros", token=admin, params=alcance)["items"]
                if i["id"] == solo_usuario)["especifico"] == 0

    api("titular_llavero", {"llavero": registrado, "correo": "otra@example.test",
                          "titular_actual": "persona@example.test"}, token=sudo)
    assert not permite(nueva_lectura) and not permite(nueva_lectura, token_otro)
    assert not any(i["id"] == registrado for i in api("llaveros", token=admin, params=alcance)["items"])
    nuevo_alcance = {**alcance, "usuario": 4}
    api("estado_llavero", {**nuevo_alcance, "llavero": registrado, "nivel": "departamento", "estado": 1}, token=admin)
    assert permite(nueva_lectura)
    api("estado_general_llavero", {"llavero": registrado, "estado": 0}, token=sudo)
    assert not permite(nueva_lectura)
    api("titular_llavero", {"llavero": registrado, "correo": None,
                          "titular_actual": "otra@example.test"}, token=sudo)
    assert any(i["id"] == registrado and i["general"] == "0" for i in api(
        "inventario_llaveros", token=sudo, params={"sin_titular": 1})["items"])

    inventario_uid = "RFID-DE-INVENTARIO"
    id_inventario = api("crear_llavero", {"nombre": "Inventario para departamento", "identificador": inventario_uid},
                        token=sudo, status=201)["id"]
    api("estado_general_llavero", {"llavero": id_inventario, "estado": 0}, token=sudo)
    # Even a leftover permission on an unowned key must not follow the new owner.
    mysql(f"INSERT INTO App_iot.llaveros_departamento VALUES ({id_inventario}, {otro}, 1)")
    desde_depto = {**alcance, "llavero": id_inventario}
    api("registrar_llavero", desde_depto, token=admin, status=403)
    assert api("registrar_llavero", desde_depto, token=sudo)["id"] == id_inventario
    api("registrar_llavero", desde_depto, token=sudo, status=409)
    lectura_inventario = {"identificador": inventario_uid}
    assert not permite(lectura_inventario)
    api("estado_general_llavero", {"llavero": id_inventario, "estado": 1}, token=sudo)
    assert permite(lectura_inventario) and not permite(lectura_inventario, token_otro)

    credencial = {"nombre": "Credencial temporal especial", "identificador": "UID-BAJA-TEST"}
    rotacion = api("crear", {"nombre": "Sala de rotación"}, token=sudo, status=201)["id"]
    asignar(rotacion, "admin", 2, sudo)
    asignar(rotacion, "persona", 3, admin)
    api("crear_llavero", {**credencial, "departamento": sin_acceso, "estado": 0}, token=admin, status=403)
    api("crear_llavero", {**credencial, "departamento": rotacion, "estado": 0, "correo": "persona@example.test"},
        token=admin, status=403)
    baja_id = api("crear_llavero", {**credencial, "departamento": rotacion, "estado": 0},
                  token=admin, status=201)["id"]
    selector = {"departamento": rotacion, "sin_titular": 1}
    assert [i["id"] for i in api("inventario_llaveros", token=admin, params=selector)["items"]] == [baja_id]
    for buscar in ("temporal especial", "Sala de rotación"):
        assert [i["id"] for i in api("inventario_llaveros", token=admin, params={"buscar": buscar})["items"]] == [baja_id]
    assert not api("inventario_llaveros", token=sudo, params={"buscar": "UID-BAJA-TEST"})["items"]
    api("registrar_llavero", {**alcance, "llavero": baja_id}, token=admin, status=403)
    asignar(rotacion, "admin", 3, sudo)
    asignar(rotacion, "otra", 2, sudo)
    otro_admin = login("otra")["token"]
    api("eliminar_llavero", {"llavero": baja_id}, token=admin, status=403)
    seleccion = {"departamento": rotacion, "usuario": 3, "llavero": baja_id}
    api("registrar_llavero", seleccion, token=otro_admin)
    ficha = api("llaveros", token=otro_admin, params={"departamento": rotacion, "usuario": 3})["items"]
    assert next(i for i in ficha if i["id"] == baja_id)["especifico"] == 0
    assert any(i["id"] == baja_id for i in api("inventario_llaveros", token=sudo, params={"buscar": "persona@example.test"})["items"])
    assert not any(i["id"] == baja_id for i in api(
        "inventario_llaveros", token=sudo, params={"buscar": "Departamento no administrado"})["items"])
    protegido = api("crear_llavero", {"nombre": "Creado por Sudo", "identificador": "UID-PROTEGIDO",
                    "departamento": rotacion, "estado": 1}, token=sudo, status=201)["id"]
    api("eliminar_llavero", {"llavero": protegido}, token=otro_admin, status=403)
    api("estado_llavero", {**alcance, "llavero": baja_id, "nivel": "departamento", "estado": 1}, token=sudo)
    assert permite({"identificador": credencial["identificador"]})
    api("eliminar_llavero", {"llavero": baja_id}, token=otro_admin)
    assert not permite({"identificador": credencial["identificador"]})
    assert mysql(f"SELECT Estado, eliminado_por FROM App_iot.Llaveros WHERE ID = {baja_id}").stdout.splitlines()[-1] == "0\t4"
    assert not any(i["id"] == baja_id for i in api("llaveros", token=otro_admin,
                   params={"departamento": rotacion, "usuario": 3})["items"])
    assert not any(i["id"] == baja_id for i in api("inventario_llaveros", token=sudo)["items"])
    api("estado_general_llavero", {"llavero": baja_id, "estado": 1}, token=sudo, status=404)
    api("crear_llavero", credencial, token=sudo, status=409)
    api("eliminar_llavero", {"llavero": protegido}, token=sudo)

    def operar(id_depto, operacion, token, status=200):
        return api("operar_puerta", {"departamento": id_depto, "operacion": operacion}, token=token, status=status)

    def estado_puerta(id_depto, token, status=200):
        return api("estado_puerta", token=token, status=status, params={"departamento": id_depto})

    def historial(id_depto, token, status=200):
        return api("historial_puerta", token=token, status=status, params={"departamento": id_depto})["items"] if status == 200 else api(
            "historial_puerta", token=token, status=status, params={"departamento": id_depto})

    assert sin_acceso in {i["id"] for i in api("departamentos_acceso", token=sudo)["items"]}
    assert sin_acceso not in {i["id"] for i in api("departamentos_acceso", token=admin)["items"]}
    accesibles = {i["id"]:i["administra"] for i in api("departamentos_acceso", token=usuario)["items"]}
    assert accesibles[depto] == 0 and sin_acceso not in accesibles
    estado_puerta(sin_acceso, usuario, status=403)
    historial(sin_acceso, usuario, status=403)
    operar(sin_acceso, "abrir", admin, status=403)
    assert not historial(sin_acceso, sudo)[0]["exitoso"]
    assert api("capacidades", token=admin)["administra"]
    assert not api("capacidades", token=login("pagina100")["token"])["administra"]
    with ThreadPoolExecutor(max_workers=2) as clientes:
        resultados = list(clientes.map(lambda _: operar(sin_acceso, "abrir", sudo, status=(200, 409)), range(2)))
    assert sum(r.get("abierta", False) for r in resultados) == 1
    assert sum("error" in r for r in resultados) == 1
    operar(sin_acceso, "cerrar", sudo)
    assert not estado_puerta(depto, usuario)["abierta"]
    abierto = operar(depto, "abrir", usuario)
    assert abierto["abierta"] and abierto["simulada"] and 0 < abierto["restante_ms"] <= 10000
    operar(depto, "abrir", sudo, status=409)
    assert not operar(depto, "cerrar", admin)["abierta"]
    assert operar(depto, "abrir", admin)["abierta"]
    # Leave the app idle past the deadline, then confirm the server closed exactly once.
    time.sleep(10.1)
    assert not estado_puerta(depto, usuario)["abierta"]
    assert not estado_puerta(depto, sudo)["abierta"]
    eventos = historial(depto, usuario)
    assert [e["accion"] for e in eventos[:5]] == ["cierre_automatico", "abrir", "cerrar", "abrir", "abrir"]
    assert eventos[0]["actor"] == "Sistema" and eventos[0]["exitoso"]
    assert eventos[0]["origen"] == "sistema" and all(e["origen"] == "app_movil" for e in eventos[1:5])
    assert (datetime.fromisoformat(eventos[0]["fecha"]) - datetime.fromisoformat(eventos[1]["fecha"])).total_seconds() == 10
    assert eventos[2]["actor"] == "Admin" and eventos[2]["exitoso"]
    assert not eventos[3]["exitoso"] and eventos[4]["actor"] == "Persona Pérez"
    api("estado_llavero", {**cambio, "nivel": "departamento", "estado": 0}, token=admin)
    api("estado_llavero", {**alcance, "llavero": id_inventario, "nivel": "departamento", "estado": 0}, token=admin)
    api("estado_llavero", {**alcance, "llavero": solo_usuario, "nivel": "departamento", "estado": 0}, token=admin)
    assert depto not in {i["id"] for i in api("departamentos_acceso", token=usuario)["items"]}
    operar(depto, "abrir", usuario, status=403)
    historial(depto, usuario, status=403)
    assert historial(depto, admin)[0]["motivo"] == "Sin permiso"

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
    eventos_lector = historial(depto, admin)
    assert eventos_lector[0]["accion"] == "validar_acceso" and eventos_lector[0]["origen"] == "telefono_nfc"
    assert eventos_lector[0]["actor"] == "Titular desconocido" and not eventos_lector[0]["exitoso"]
    assert eventos_lector[1]["origen"] == "telefono_nfc" and eventos_lector[1]["exitoso"]
    assert eventos_lector[1]["actor"] == "Persona Pérez"
    assert any(e["origen"] == "llavero_fisico" and e["exitoso"] for e in eventos_lector)
    assert not estado_puerta(depto, admin)["abierta"]
    ficha_movil = next(i for i in api("llaveros", token=sudo, params=alcance)["items"] if i["general"] == "1"
                      and i["nombre"] == "Llave móvil")
    assert not ficha_movil["puede_desasignar"]
    api("desasignar_llavero", {"llavero": ficha_movil["id"], "usuario": 3}, token=sudo, status=403)

    ambito_ajeno = {"departamento": rotacion, "usuario": 3, "llavero": id_inventario, "nivel": "departamento"}
    api("estado_llavero", {**ambito_ajeno, "estado": 1}, token=sudo)
    desasignar = {"llavero": id_inventario, "usuario": 3}
    api("desasignar_llavero", desasignar, token=admin, status=403)
    assert not next(i for i in api("llaveros", token=admin, params=alcance)["items"]
                    if i["id"] == id_inventario)["puede_desasignar"]
    api("estado_llavero", {**ambito_ajeno, "estado": 0}, token=sudo)
    api("desasignar_llavero", {**desasignar, "usuario": 4}, token=admin, status=409)
    api("desasignar_llavero", desasignar, token=admin)
    libres = api("inventario_llaveros", token=admin, params={"departamento": depto, "sin_titular": 1})["items"]
    assert next(i for i in libres if i["id"] == id_inventario)["titular"] is None
    assert not any(i["id"] == id_inventario for i in api("llaveros", token=admin, params=alcance)["items"])
    assert not permite(lectura_inventario) and not permite(lectura_inventario, token_otro)
    api("desasignar_llavero", {"llavero": registrado, "usuario": 3}, token=usuario, status=403)

    api("estado_llavero", {**cambio, "nivel": "departamento", "estado": 1}, token=admin)
    assert permite(entrada) and permite(entrada, token_otro)
    api("quitar_miembro", {"departamento": depto, "usuario": 2}, token=admin, status=403)
    api("quitar_miembro", alcance, token=admin)
    assert not permite(entrada) and permite(entrada, token_otro)
    assert not permite(lectura_nfc())
    assert depto not in {i["id"] for i in api("departamentos_acceso", token=usuario)["items"]}
    asignar(depto, "persona", 3, admin)
    ficha = api("llaveros", token=admin, params=alcance)["items"]
    assert any(i["id"] == cambio["llavero"] for i in ficha)
    assert all(i["especifico"] == 0 for i in ficha)
    assert not permite(entrada) and permite(entrada, token_otro)
    api("quitar_miembro", {"departamento": nuevo, "usuario": 3}, token=sudo)
    assert all(i["id"] != 3 for i in api("miembros", token=sudo, params={"departamento": nuevo})["items"])
    api("baja", {"departamento": depto}, token=sudo)
    assert not permite(lectura_nfc()) and not permite(entrada)
    assert permite(entrada, token_otro)
    api("cerrar", {}, token=admin)
    api("departamentos", token=admin, status=401)
    print("Integración correcta: revocación de miembros, desasignación, puertas y origen RFID/NFC/App.")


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
                mysql("USE App_iot;\n" + (BACKEND / "migrations/002_puertas_simuladas.sql").read_text())
                mysql("USE App_iot;\n" + (BACKEND / "migrations/003_inventario_llaveros.sql").read_text())
                mysql("USE App_iot;\n" + (BACKEND / "migrations/004_origen_eventos_puerta.sql").read_text())
                mysql("""
                    CREATE USER 'appiot_departamentos'@'localhost' IDENTIFIED BY 'clave-fixture';
                    GRANT SELECT, INSERT, UPDATE ON App_iot.puertas TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT, INSERT ON App_iot.eventos_puerta TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT ON App_iot.usuarios TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT ON App_iot.Roles TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT, INSERT, UPDATE ON App_iot.departamentos TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT, INSERT, UPDATE, DELETE ON App_iot.departamentos_usuarios TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT, INSERT, UPDATE ON App_iot.Llaveros TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT, INSERT, DELETE ON App_iot.llaveros_usuarios TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT, INSERT, UPDATE, DELETE ON App_iot.llaveros_departamento TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT, INSERT, DELETE ON App_iot.sesiones_departamentos TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT ON App_iot.lectores_departamento TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT, INSERT ON App_iot.llaveros_moviles TO 'appiot_departamentos'@'localhost';
                    GRANT SELECT, INSERT, DELETE ON App_iot.desafios_lector TO 'appiot_departamentos'@'localhost';
                """)
                with socket.socket() as reserva:
                    reserva.bind(("127.0.0.1", 0))
                    puerto = reserva.getsockname()[1]
                entorno = {**os.environ, "APPIOT_DSN": f"mysql:unix_socket={sock};dbname=App_iot;charset=utf8mb4",
                           "APPIOT_DB_USER": "appiot_departamentos", "APPIOT_DB_PASSWORD": "clave-fixture", "APPIOT_LEGACY_PASSWORDS": "1", "PHP_CLI_SERVER_WORKERS": "2"}
                servidor_http = subprocess.Popen(
                    ["php", "-S", f"127.0.0.1:{puerto}", "-t", BACKEND / "public"],
                    env=entorno, stdout=log, stderr=log, start_new_session=True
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
                    os.killpg(servidor_http.pid, signal.SIGTERM)
                    servidor_http.wait(timeout=10)
            except Exception:
                log.seek(0)
                print("".join(log.readlines()[-40:]))
                raise
            finally:
                servidor.terminate()
                servidor.wait(timeout=10)


if __name__ == "__main__":
    main()
