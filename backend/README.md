# Gestión de departamentos y llaves

## Prueba local

Ejecuta `python3 backend/tests/integracion.py` en un equipo con Python, MariaDB, PHP con `pdo_mysql` y OpenSSL. La prueba crea una base temporal, aplica la migración y simula dos lectores. La prueba no usa la instancia EC2.

Cuando la nueva API esté publicada, compila Android en `debug` con la dirección del servidor académico:

```bash
bash gradlew assembleDebug testDebugUnitTest \
  -PappiotDepartamentosUrl=http://100.26.70.56/departamentos.php
```

Para ejecutar desde Android Studio, agrega `appiotDepartamentosUrl=http://100.26.70.56/departamentos.php` a tu archivo local `~/.gradle/gradle.properties`, sincroniza el proyecto y usa la variante `debug`.

La nueva API admite HTTP en `debug` y HTTPS en ambas variantes. Cuando falta la propiedad o se compila `release` con una URL HTTP, la app usa el inicio de sesión anterior y mantiene ocultas las funciones de la nueva API. Las credenciales de la nueva API se envían en el cuerpo de un `POST`.

## Preparación del servidor de pruebas

1. En una copia de `App_iot`, ejecutar `migrations/preflight_departamentos.sql`. Resolver las filas marcadas y comprobar que las tablas coinciden con el esquema esperado. Aplicar `migrations/001_departamentos.sql` sobre la copia. MariaDB confirma cada sentencia DDL por separado.
2. Publicar únicamente `public/departamentos.php`. Para la evaluación con datos ficticios se puede usar la IP por HTTP junto con una compilación `debug`. Configurar `APPIOT_DSN` (incluido `charset=utf8mb4`), `APPIOT_DB_USER` y `APPIOT_DB_PASSWORD`, o usar `/etc/appiot/departamentos.ini` con las claves `dsn`, `usuario`, `clave` y `claves_legacy`. Restringir la lectura del archivo al usuario de PHP y al administrador del servidor. Activar `APPIOT_LEGACY_PASSWORDS=1` o `claves_legacy=1` si se confirma que existen contraseñas en texto plano que deban seguir funcionando durante la transición. Configurar límites de solicitudes en el servidor para el inicio de sesión y para cada lector.
3. Verificar que el servidor web reenvía `Authorization` a PHP. Usar una cuenta de base de datos limitada a las consultas y operaciones del módulo. Validar con el CRUD de usuarios existente qué hacer al eliminar una cuenta con membresías o llaveros. Las claves foráneas impiden dejar asociaciones con cuentas inexistentes.
4. Registrar un lector de pruebas con su departamento y un token aleatorio de 32 bytes, codificado como 64 caracteres hexadecimales en minúscula. Colocar el token en el firmware y almacenar únicamente su SHA-256 hexadecimal en `lectores_departamento.token_hash`. El departamento utilizado en cada autorización se obtiene del lector autenticado.

## Contrato de la API

URL `departamentos.php?accion=...`. Enviar JSON en solicitudes POST y usar `Authorization: Bearer <token>` donde corresponda. La sesión humana dura ocho horas. Las credenciales de lector y de usuario tienen alcances distintos.

| Acción | Método | Entrada |
|---|---|---|
| `sesion` | POST | `email`, `clave`. Devuelve `token`, `usuario`, `sudo` y `administra`. |
| `cerrar` | POST | JSON vacío. Revoca el token de usuario. |
| `departamentos` | GET | Devuelve `items` con los departamentos que puede gestionar el usuario. |
| `miembros` | GET | `departamento`. Devuelve `items` con los miembros y sus roles. |
| `llaveros` | GET | `departamento`, `usuario`. Devuelve `items` con ambos estados. |
| `crear` | POST | `nombre`. Sudo puede asignar a continuación un administrador. |
| `baja` | POST | `departamento`. Conserva las asociaciones y deniega el acceso. |
| `asignar` | POST | `departamento`, `email` de una cuenta activa y `rol` (2 o 3). |
| `agregar_llavero` | POST | `departamento`, `usuario`, `nombre`, `identificador`. Usa el mismo identificador que entrega el lector. |
| `estado_llavero` | POST | `departamento`, `usuario`, `llavero`, `nivel` (`general` o `departamento`), `estado` (0 o 1). |
| `llave_movil` | POST | `clave_publica` P-256 en DER, codificada en Base64. Devuelve el identificador que el administrador habilita para ese miembro. |
| `desafio` | POST | JSON vacío, con token del lector. Devuelve un desafío hexadecimal de 32 bytes válido durante 30 segundos. |
| `validar` | POST | Con token del lector. Para un llavero físico, `identificador`. Para un móvil, también `desafio` y `firma`. Devuelve `permitido`. |

Para reasignar un administrador, Sudo puede cambiar su rol a Usuario y después asignar el rol Administrador a otra cuenta. El esquema admite un departamento nuevo sin administrador hasta que se haga la asignación.

## Lector móvil de prueba

El lector debe admitir NFC-A con ISO-DEP y transmitir APDU. Configura el intercambio de prueba con el teléfono desbloqueado y la llave activada desde el menú de Android.

1. Obtener un desafío usando el token del lector.
2. Seleccionar el AID de prueba con el APDU hexadecimal `00 A4 04 00 07 F0 41 50 50 49 4F 54`. Esperar `90 00`.
3. Enviar `80 10 00 00 20` seguido de los 32 bytes del desafío. La respuesta contiene 32 bytes de identificador (SHA-256 de la clave pública), la firma ECDSA en DER y el estado `90 00`.
4. Enviar a `validar` el identificador en hex con prefijo `movil:`, el desafío y la firma en hex. El desafío se consume al verificar una firma válida y se vincula al lector que lo pidió. Abrir solo ante una respuesta `permitido: true`.

La prueba de integración simula la firma y el lector en software. La compatibilidad física, la latencia y el comportamiento del firmware ante pérdida de conexión se comprueban con el hardware de evaluación. El registro de llaveros físicos en Android usa un identificador ingresado manualmente.
