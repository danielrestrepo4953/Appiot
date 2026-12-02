# Gestión de departamentos y llaves

## Prueba local

Ejecuta `python3 backend/tests/integracion.py` en un equipo con Python, MariaDB, PHP con `pdo_mysql` y OpenSSL. La prueba crea una base temporal, aplica la migración y simula dos lectores. La prueba no usa la instancia EC2.

La variante `debug` usa por defecto la dirección HTTP del servidor académico en EC2. Para probar contra otro servidor, indica su URL:

```bash
bash gradlew assembleDebug testDebugUnitTest \
  -PappiotDepartamentosUrl=http://tu-servidor/departamentos.php
```

En Android Studio basta seleccionar la variante `debug` y pulsar Run. Puedes cambiar la URL agregando `appiotDepartamentosUrl` a tu archivo local `~/.gradle/gradle.properties` y sincronizando el proyecto.

La nueva API admite HTTP en `debug` y HTTPS en ambas variantes. Cuando se compila `release` sin una URL HTTPS, la app usa el inicio de sesión anterior y mantiene ocultas las funciones de la nueva API. Las credenciales de la nueva API se envían en el cuerpo de un `POST`.

## Preparación del servidor de pruebas

1. En una copia de `App_iot`, ejecutar `migrations/preflight_departamentos.sql`. Resolver las filas marcadas y comprobar que las tablas coinciden con el esquema esperado. Aplicar `migrations/001_departamentos.sql` sobre la copia. MariaDB confirma cada sentencia DDL por separado.
2. Publicar únicamente `public/departamentos.php`. Para la evaluación con datos ficticios se puede usar la IP por HTTP junto con una compilación `debug`. Configurar `APPIOT_DSN` (incluido `charset=utf8mb4`), `APPIOT_DB_USER` y `APPIOT_DB_PASSWORD` fuera del directorio público. Activar `APPIOT_LEGACY_PASSWORDS=1` solo si se confirma que existen contraseñas en texto plano que deban seguir funcionando durante la transición. Configurar límites de solicitudes en el servidor para el inicio de sesión y para cada lector.
3. Verificar que el servidor web reenvía `Authorization` a PHP. Usar una cuenta de base de datos limitada a las consultas y operaciones del módulo. Validar con el CRUD de usuarios existente qué hacer al eliminar una cuenta con membresías o llaveros. Las claves foráneas impiden dejar asociaciones con cuentas inexistentes.
4. Registrar un lector de pruebas con su departamento y un token aleatorio de 32 bytes, codificado como 64 caracteres hexadecimales en minúscula. Colocar el token en el firmware y almacenar únicamente su SHA-256 hexadecimal en `lectores_departamento.token_hash`. El departamento utilizado en cada autorización se obtiene del lector autenticado.

## Contrato de la API

URL `departamentos.php?accion=...`. Enviar JSON en solicitudes POST y usar `Authorization: Bearer <token>` donde corresponda. La sesión humana dura ocho horas. Las credenciales de lector y de usuario tienen alcances distintos.

| Acción | Método | Entrada |
|---|---|---|
| `sesion` | POST | `email`, `clave`. Devuelve `token`, `usuario`, `sudo`, `administra` y `nombre_completo` de la cuenta autenticada. |
| `cerrar` | POST | JSON vacío. Revoca el token de usuario. |
| `departamentos` | GET | Devuelve `items` con los departamentos que puede gestionar el usuario. |
| `quitar_miembro` | POST | `departamento` y `usuario`. Revoca la membresía e inhabilita únicamente los permisos de ese departamento. Un administrador solo puede quitar miembros con rol Usuario. |
| `miembros` | GET | `departamento`. Devuelve `items` con los miembros y sus roles. |
| `llaveros` | GET | `departamento`, `usuario`. Devuelve todos los llaveros del miembro. `tiene_permiso` indica si existe una asignación para ese departamento. |
| `inventario_llaveros` | GET | Sudo y administradores. Filtros `departamento`, `buscar` por nombre, correo o departamento vinculado, y `sin_titular=1`. El filtro `correo` exacto está reservado a Sudo. |
| `crear_llavero` | POST | Sudo puede crear sin departamento ni titular. Un administrador debe enviar `nombre`, `identificador`, `departamento` y `estado` inicial (0 o 1). El llavero queda sin titular. |
| `candidatos_titular` | GET | Solo Sudo. `buscar` y `pagina` opcionales. Devuelve cuentas activas con búsqueda por nombre, apellido y correo. |
| `titular_llavero` | POST | Solo Sudo. `llavero`, `titular_actual` (correo o null) y `usuario` (ID del nuevo titular) o `correo` (correo del nuevo titular o null para quitarlo). Revoca los permisos existentes al cambiar el titular físico. |
| `eliminar_llavero` | POST | `llavero`. Sudo puede darlo de baja. Un administrador solo puede dar de baja un llavero creado por un administrador y cuyo departamento responsable gestiona actualmente. |
| `desasignar_llavero` | POST | `llavero` y `usuario` titular esperado. Retira titular y permisos de un llavero físico. Un administrador debe gestionar el departamento responsable y todos los departamentos con permisos activos del llavero. |
| `estado_general_llavero` | POST | Solo Sudo. `llavero` y `estado` (0 o 1). |
| `destinos_llavero` | GET | `departamento`, `usuario`. Compatibilidad con versiones anteriores. Devuelve el departamento abierto. |
| `registrar_llavero` | POST | `departamento`, `usuario`, `nombre`, `identificador`. Registra el llavero y habilita solo el departamento abierto. Enviar `llavero` para asignar una credencial física sin titular. El administrador solo puede seleccionar del inventario de ese departamento y se aplica el estado inicial de la credencial. El alta directa con `nombre` e `identificador` queda disponible para clientes anteriores con Sudo. |
| `crear` | POST | `nombre`. Sudo puede asignar a continuación un administrador. |
| `baja` | POST | `departamento`. Conserva las asociaciones y deniega el acceso. |
| `candidatos` | GET | `departamento`, `rol` (2 o 3), `buscar` y `pagina` opcionales. Devuelve hasta 40 cuentas activas con su rol en ese departamento y `hay_mas`. |
| `asignar` | POST | `departamento`, `usuario` (ID de una cuenta activa) y `rol` (2 o 3). Sudo puede enviar `cambiar_rol: true` para modificar una membresía existente. Los clientes anteriores pueden seguir enviando `email`. |
| `agregar_llavero` | POST | `departamento`, `usuario`, `nombre`, `identificador`. Usa el mismo identificador que entrega el lector. |
| `estado_llavero` | POST | `departamento`, `usuario`, `llavero`, `nivel` (`general` o `departamento`), `estado` (0 o 1). |
| `llave_movil` | POST | `clave_publica` P-256 en DER, codificada en Base64. Devuelve el identificador que el administrador habilita para ese miembro. |
| `desafio` | POST | JSON vacío, con token del lector. Devuelve un desafío hexadecimal de 32 bytes válido durante 30 segundos. |
| `validar` | POST | Con token del lector. Para un llavero físico, `identificador`. Para un móvil, también `desafio` y `firma`. Devuelve `permitido`. |

Para reasignar un administrador, Sudo puede mantener pulsado al administrador en la lista de miembros, confirmar el cambio a Usuario y después asignar el rol Administrador a otra cuenta. Una cuenta puede administrar varios departamentos. El esquema admite un departamento nuevo sin administrador hasta que se haga la asignación.

Para actualizar una instalación existente, la cuenta de base de datos de la API necesita también permiso `DELETE` en `llaveros_usuarios` y `llaveros_departamento` para revocar los accesos al transferir o quitar un titular. El cambio reutiliza las tablas existentes. Las llaves móviles siguen vinculadas al teléfono que las registró y se pueden bloquear desde el inventario.

## Inventario por departamento

Aplicar `migrations/003_inventario_llaveros.sql`. La migración deja como desconocido el origen de los llaveros existentes y conserva sus permisos. La baja lógica retira el llavero de la app, borra sus permisos de acceso y mantiene reservado su identificador físico. Los administradores gestionan su inventario por el departamento responsable y Sudo puede dar de baja las credenciales de cualquier origen. La versión anterior de Android seguirá leyendo los llaveros, pero el alta de un administrador ahora se realiza desde el inventario.

## Puertas simuladas e historial

Aplicar `migrations/002_puertas_simuladas.sql` después de la migración inicial. La cuenta de la API requiere `SELECT, INSERT, UPDATE` en `puertas` y `SELECT, INSERT` en `eventos_puerta`. La app usa una puerta por departamento. El estado abierto vence a los 10 segundos en el servidor. La siguiente consulta materializa el cierre automático en el historial con la fecha del vencimiento, aunque el teléfono haya salido de la pantalla. Los eventos se guardan en UTC y Android los muestra en la hora local del dispositivo.

| Acción | Método | Entrada |
|---|---|---|
| `capacidades` | GET | Devuelve `sudo`, `administra` y `nombre_completo` para la sesión activa. |
| `departamentos_acceso` | GET | Lista departamentos operables, cada uno con su indicador de administración. |
| `estado_puerta` | GET | `departamento`. Devuelve `abierta`, `restante_ms` y `simulada`. |
| `operar_puerta` | POST | `departamento`, `operacion` (`abrir` o `cerrar`). Devuelve el estado resultante. |
| `historial_puerta` | GET | `departamento` y, para paginar, `antes` (ID del último evento visible). |

Aplicar también `migrations/004_origen_eventos_puerta.sql` y conceder `DELETE` en `departamentos_usuarios` a la cuenta de la API. El historial distingue las acciones de la app, los cierres automáticos y las validaciones NFC/RFID hechas por lectores autenticados. Una validación registra autorización o rechazo. La confirmación física requerirá un evento del hardware. Los eventos anteriores conservan el origen sin registrar. Los intentos autenticados y rechazados sobre departamentos activos se registran como fallidos. El usuario común necesita una membresía y al menos una llave habilitada para operar y consultar los eventos de ese departamento.

## Lector móvil de prueba

El lector debe admitir NFC-A con ISO-DEP y transmitir APDU. Configura el intercambio de prueba con el teléfono desbloqueado y la llave activada desde el menú de Android.

1. Obtener un desafío usando el token del lector.
2. Seleccionar el AID de prueba con el APDU hexadecimal `00 A4 04 00 07 F0 41 50 50 49 4F 54`. Esperar `90 00`.
3. Enviar `80 10 00 00 20` seguido de los 32 bytes del desafío. La respuesta contiene 32 bytes de identificador (SHA-256 de la clave pública), la firma ECDSA en DER y el estado `90 00`.
4. Enviar a `validar` el identificador en hex con prefijo `movil:`, el desafío y la firma en hex. El desafío se consume al verificar una firma válida y se vincula al lector que lo pidió. Abrir solo ante una respuesta `permitido: true`.

La prueba de integración simula la firma y el lector en software. La compatibilidad física, la latencia y el comportamiento del firmware ante pérdida de conexión se comprueban con el hardware de evaluación. El registro de llaveros físicos en Android usa un identificador ingresado manualmente.
