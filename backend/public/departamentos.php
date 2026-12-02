<?php
declare(strict_types=1);

header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');

final class ApiError extends RuntimeException {}

function respuesta(array $datos, int $estado = 200): never
{
    http_response_code($estado);
    echo json_encode($datos, JSON_THROW_ON_ERROR | JSON_UNESCAPED_UNICODE);
    exit;
}

function consulta(string $sql, array $params = []): PDOStatement
{
    global $db;
    $stmt = $db->prepare($sql);
    $stmt->execute($params);
    return $stmt;
}

function texto(array $entrada, string $campo, int $max): string
{
    $valor = $entrada[$campo] ?? null;
    if (!is_string($valor) || trim($valor) === '' || strlen(trim($valor)) > $max) {
        throw new ApiError("Campo inválido: $campo", 400);
    }
    return trim($valor);
}

function entero(array $entrada, string $campo): int
{
    $valor = filter_var($entrada[$campo] ?? null, FILTER_VALIDATE_INT);
    if ($valor === false || $valor < 1 || $valor > 2147483647) {
        throw new ApiError("Campo inválido: $campo", 400);
    }
    return $valor;
}

function estado(array $entrada): int
{
    $valor = $entrada['estado'] ?? null;
    if ($valor !== 0 && $valor !== 1) {
        throw new ApiError('Estado inválido', 400);
    }
    return $valor;
}

function token(): string
{
    $cabecera = $_SERVER['HTTP_AUTHORIZATION'] ?? '';
    if (!preg_match('/^Bearer ([a-f0-9]{64})$/D', $cabecera, $matches)) {
        throw new ApiError('Autenticación requerida', 401);
    }
    return hash('sha256', $matches[1]);
}

function esSudo(array $usuario): bool
{
    return (int)$usuario['rol_id'] === 1;
}

function exigirSudo(array $usuario): void
{
    if (!esSudo($usuario)) {
        throw new ApiError('Operación reservada a Sudo', 403);
    }
}

function departamento(array $usuario, int $id, bool $bloquear): void
{
    $sql = 'SELECT ID FROM departamentos WHERE ID = ? AND activo = 1';
    if ($bloquear) {
        $sql .= ' FOR UPDATE';
    }
    if (!consulta($sql, [$id])->fetchColumn()) {
        throw new ApiError('Departamento no disponible', 404);
    }
    if (!esSudo($usuario) && !consulta(
        'SELECT 1 FROM departamentos_usuarios WHERE id_depto = ? AND id_usuario = ? AND rol_usuario = 2',
        [$id, $usuario['id']]
    )->fetchColumn()) {
        throw new ApiError('Departamento fuera de tu administración', 403);
    }
}

function exigirMiembro(int $depto, int $miembro): void
{
    if (!consulta(
        'SELECT 1 FROM departamentos_usuarios WHERE id_depto = ? AND id_usuario = ?',
        [$depto, $miembro]
    )->fetchColumn()) {
        throw new ApiError('Usuario fuera del departamento', 404);
    }
}

function rolAsignable(array $operador, array $entrada): int
{
    $rol = entero($entrada, 'rol');
    if ($rol !== 3 && ($rol !== 2 || !esSudo($operador))) {
        throw new ApiError('No puedes asignar ese rol', 403);
    }
    return $rol;
}

function usuarioPorCorreo(array $entrada, bool $activo = true): int
{
    $correo = texto($entrada, 'correo', 100);
    $sql = 'SELECT id FROM usuarios WHERE email = ?' . ($activo ? ' AND estado = 1' : '');
    $ids = consulta($sql . ' LIMIT 2', [$correo])->fetchAll();
    if (count($ids) !== 1) {
        throw new ApiError('No se encontró una cuenta activa y sincronizada con ese correo', 404);
    }
    return (int)$ids[0]['id'];
}

function crearLlaveroFisico(array $entrada, array $operador, ?int $depto = null, ?int $estadoInicial = null): int
{
    global $db;
    $identificador = texto($entrada, 'identificador', 255);
    if (str_starts_with(strtolower($identificador), 'movil:')) {
        throw new ApiError('Usa Llave móvil para registrar este teléfono', 400);
    }
    $nombre = texto($entrada, 'nombre', 255);
    consulta(
        "INSERT INTO Llaveros (Nombre, MAC, Estado, creado_por, creado_como_sudo, depto_gestion, estado_inicial_depto)
         VALUES (?, ?, '1', ?, ?, ?, ?)",
        [$nombre, $identificador, $operador['id'], (int)esSudo($operador), $depto, $estadoInicial]
    );
    return (int)$db->lastInsertId();
}

function bloquearLlavero(int $llavero): array
{
    $fila = consulta(
        'SELECT depto_gestion, creado_como_sudo, estado_inicial_depto FROM Llaveros
         WHERE ID = ? AND eliminado_en IS NULL FOR UPDATE', [$llavero]
    )->fetch();
    if (!$fila) {
        throw new ApiError('Llavero no encontrado', 404);
    }
    return $fila;
}

function fijarPermisoLlavero(int $llavero, int $depto, int $estado): void
{
    consulta(
        'INSERT INTO llaveros_departamento (id_llavero, id_depto, estado) VALUES (?, ?, ?)
         ON DUPLICATE KEY UPDATE estado = VALUES(estado)', [$llavero, $depto, $estado]
    );
}

function patronBusqueda(array $entrada): string
{
    $busqueda = $entrada['buscar'] ?? '';
    if (!is_string($busqueda) || strlen($busqueda) > 400) {
        throw new ApiError('Búsqueda inválida', 400);
    }
    return '%' . strtr(trim($busqueda), ['!' => '!!', '%' => '!%', '_' => '!_']) . '%';
}

function candidatos(array $entrada, ?int $depto = null): array
{
    $pagina = isset($entrada['pagina']) ? entero($entrada, 'pagina') : 1;
    $tamano = 40;
    $offset = ($pagina - 1) * $tamano;
    $roles = $depto === null ? '' : ', m.rol_usuario AS rol, r.Nombre AS nombre_rol';
    $union = $depto === null ? '' : ' LEFT JOIN departamentos_usuarios m ON m.id_usuario = u.id AND m.id_depto = ?
                                     LEFT JOIN Roles r ON r.ID = m.rol_usuario';
    $params = $depto === null ? [] : [$depto];
    $params[] = patronBusqueda($entrada);
    $items = consulta(
        "SELECT u.id, u.nombre, u.apellido, u.email$roles FROM usuarios u$union
         WHERE u.estado = 1 AND CONCAT_WS(' ', u.nombre, u.apellido, u.email) LIKE ? ESCAPE '!'
         ORDER BY u.nombre, u.apellido, u.id LIMIT 41 OFFSET $offset", $params
    )->fetchAll();
    return ['items' => array_slice($items, 0, $tamano), 'hay_mas' => count($items) > $tamano];
}

function nombreCuenta(array $usuario): string
{
    return trim(trim($usuario['nombre']) . ' ' . trim($usuario['apellido'] ?? ''));
}

function administraDepartamentos(array $usuario): bool
{
    return esSudo($usuario) || (bool)consulta(
            'SELECT 1 FROM departamentos_usuarios m JOIN departamentos d ON d.ID = m.id_depto
             WHERE m.id_usuario = ? AND m.rol_usuario = 2 AND d.activo = 1 LIMIT 1', [$usuario['id']]
    )->fetchColumn();
}

function alcancePuerta(array $usuario): string
{
    return esSudo($usuario) ? '1' : 'EXISTS (
        SELECT 1 FROM departamentos_usuarios m WHERE m.id_depto = d.ID AND m.id_usuario = ?
        AND (m.rol_usuario = 2 OR EXISTS (
            SELECT 1 FROM llaveros_usuarios lu JOIN Llaveros l ON l.ID = lu.id_llavero AND l.Estado = \'1\' AND l.eliminado_en IS NULL
            JOIN llaveros_departamento ld ON ld.id_llavero = l.ID AND ld.id_depto = d.ID AND ld.estado = 1
            WHERE lu.id_usuario = m.id_usuario
        ))
    )';
}

function alcanceDesasignacion(array $operador): array
{
    $fisico = 'NOT EXISTS (SELECT 1 FROM llaveros_moviles lm WHERE lm.id_llavero = l.ID)';
    if (esSudo($operador)) {
        return [$fisico, []];
    }
    return [$fisico . ' AND EXISTS (
        SELECT 1 FROM departamentos d JOIN departamentos_usuarios m ON m.id_depto = d.ID
        WHERE d.ID = l.depto_gestion AND d.activo = 1 AND m.id_usuario = ? AND m.rol_usuario = 2
    ) AND NOT EXISTS (
        SELECT 1 FROM llaveros_departamento ld JOIN departamentos d ON d.ID = ld.id_depto
        WHERE ld.id_llavero = l.ID AND ld.estado = 1 AND d.activo = 1
        AND NOT EXISTS (SELECT 1 FROM departamentos_usuarios m
                        WHERE m.id_depto = d.ID AND m.id_usuario = ? AND m.rol_usuario = 2)
    )', [$operador['id'], $operador['id']]];
}

function eventoPuerta(int $depto, ?array $usuario, string $accion, bool $exito, ?string $motivo = null,
                     ?string $momento = null, ?int $apertura = null, string $origen = 'app_movil'): int
{
    global $db;
    $actor = $origen === 'sistema' ? 'Sistema' : 'Titular desconocido';
    if ($usuario !== null) {
        $actor = consulta(
            "SELECT CONCAT_WS(' ', nombre, apellido) FROM usuarios WHERE id = ?", [$usuario['id']]
        )->fetchColumn() ?: 'Titular desconocido';
    }
    consulta(
        'INSERT INTO eventos_puerta
         (id_depto,id_usuario,actor,accion,exitoso,motivo,ocurrido_en,apertura_id,origen)
         VALUES (?,?,?,?,?,?,COALESCE(?, UTC_TIMESTAMP(6)),?,?)',
        [$depto, $usuario['id'] ?? null, $actor, $accion, (int)$exito, $motivo, $momento, $apertura, $origen]
    );
    return (int)$db->lastInsertId();
}

function estadoPuerta(int $depto): array
{
    $fila = consulta(
        'SELECT cerrar_en, apertura_id, GREATEST(0, TIMESTAMPDIFF(MICROSECOND, UTC_TIMESTAMP(6), cerrar_en)) AS restante
         FROM puertas WHERE id_depto = ? FOR UPDATE', [$depto]
    )->fetch();
    if ($fila['cerrar_en'] !== null && (int)$fila['restante'] === 0) {
        eventoPuerta($depto, null, 'cierre_automatico', true, null, $fila['cerrar_en'], (int)$fila['apertura_id'], 'sistema');
        consulta('UPDATE puertas SET cerrar_en = NULL, apertura_id = NULL WHERE id_depto = ?', [$depto]);
        $fila['cerrar_en'] = null;
    }
    return $fila;
}

try {
    $accion = $_GET['accion'] ?? '';
    $lecturas = ['departamentos', 'miembros', 'llaveros', 'candidatos', 'candidatos_titular', 'inventario_llaveros', 'destinos_llavero', 'departamentos_acceso', 'estado_puerta', 'historial_puerta', 'capacidades'];
    $escrituras = ['sesion', 'cerrar', 'crear', 'baja', 'asignar', 'agregar_llavero', 'estado_llavero', 'desafio', 'validar', 'llave_movil', 'crear_llavero', 'titular_llavero', 'estado_general_llavero', 'registrar_llavero', 'operar_puerta', 'eliminar_llavero', 'quitar_miembro', 'desasignar_llavero'];
    if (!in_array($accion, [...$lecturas, ...$escrituras], true)) {
        throw new ApiError('Operación desconocida', 404);
    }
    $lectura = in_array($accion, $lecturas, true);
    if (($_SERVER['REQUEST_METHOD'] ?? '') !== ($lectura ? 'GET' : 'POST')) {
        throw new ApiError('Método inválido', 405);
    }
    $entrada = $lectura ? $_GET : json_decode(file_get_contents('php://input', false, null, 0, 8192), true, 16, JSON_THROW_ON_ERROR);
    if (!is_array($entrada)) {
        throw new ApiError('Solicitud inválida', 400);
    }
    $config = [];
    if (getenv('APPIOT_DSN') === false) {
        $archivo = '/etc/appiot/departamentos.ini';
        if (!is_readable($archivo) || ($config = parse_ini_file($archivo, false, INI_SCANNER_RAW)) === false) {
            throw new RuntimeException('Configuración de base de datos no disponible');
        }
    }
    $db = new PDO(
        getenv('APPIOT_DSN') ?: $config['dsn'],
        getenv('APPIOT_DB_USER') ?: ($config['usuario'] ?? ''),
        getenv('APPIOT_DB_PASSWORD') !== false ? getenv('APPIOT_DB_PASSWORD') : ($config['clave'] ?? ''),
        [
            PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
            PDO::ATTR_EMULATE_PREPARES => false,
            PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
        ]
    );

    if ($accion === 'sesion') {
        $email = texto($entrada, 'email', 100);
        $clave = $entrada['clave'] ?? null;
        $cuenta = consulta(
            'SELECT id, clave, rol_id, estado, nombre, apellido FROM usuarios WHERE email = ? LIMIT 2', [$email]
        )->fetchAll();
        if (count($cuenta) !== 1 || !is_string($clave) || strlen($clave) > 1024) {
            throw new ApiError('Credenciales inválidas', 401);
        }
        $usuario = $cuenta[0];
        $guardada = $usuario['clave'];
        $valida = is_string($guardada) && $guardada !== '' &&
            (password_verify($clave, $guardada) ||
             ((getenv('APPIOT_LEGACY_PASSWORDS') ?: ($config['claves_legacy'] ?? '0')) === '1' &&
              password_get_info($guardada)['algo'] === null && hash_equals($guardada, $clave)));
        if (!$valida) {
            throw new ApiError('Credenciales inválidas', 401);
        }
        if ((int)$usuario['estado'] !== 1) {
            throw new ApiError('La cuenta está deshabilitada', 403);
        }
        $token = bin2hex(random_bytes(32));
        consulta('DELETE FROM sesiones_departamentos WHERE expira <= UTC_TIMESTAMP()');
        consulta(
            'INSERT INTO sesiones_departamentos VALUES (?, ?, UTC_TIMESTAMP() + INTERVAL 8 HOUR)',
            [hash('sha256', $token), $usuario['id']]
        );
        $administra = administraDepartamentos($usuario);
        respuesta(['token' => $token, 'sudo' => esSudo($usuario), 'administra' => $administra, 'usuario' => (int)$usuario['id'], 'nombre_completo' => nombreCuenta($usuario)]);
    }

    if (in_array($accion, ['desafio', 'validar'], true)) {
        $lector = consulta('SELECT id, id_depto FROM lectores_departamento WHERE token_hash = ?', [token()])->fetch();
        if (!$lector) {
            throw new ApiError('Lector sin autorización', 401);
        }
        if ($accion === 'desafio') {
            $desafio = bin2hex(random_bytes(32));
            consulta('DELETE FROM desafios_lector WHERE expira <= UTC_TIMESTAMP()');
            consulta(
                'INSERT INTO desafios_lector VALUES (?, ?, UTC_TIMESTAMP() + INTERVAL 30 SECOND)',
                [$desafio, $lector['id']]
            );
            respuesta(['desafio' => $desafio]);
        }
        $identificador = texto($entrada, 'identificador', 255);
        $depto = (int)$lector['id_depto'];
        $db->beginTransaction();
        $activo = (int)consulta('SELECT activo FROM departamentos WHERE ID = ? FOR UPDATE', [$depto])->fetchColumn() === 1;
        consulta('INSERT IGNORE INTO puertas (id_depto) VALUES (?)', [$depto]);
        estadoPuerta($depto);
        $llavero = consulta(
            'SELECT l.ID, l.Estado, lu.id_usuario, lm.clave_publica
             FROM Llaveros l LEFT JOIN llaveros_usuarios lu ON lu.id_llavero = l.ID
             LEFT JOIN llaveros_moviles lm ON lm.id_llavero = l.ID
             WHERE l.MAC = ? AND l.eliminado_en IS NULL FOR UPDATE', [$identificador]
        )->fetch();
        $clave = $llavero['clave_publica'] ?? null;
        $esMovil = $clave !== null || str_starts_with($identificador, 'movil:') ||
            isset($entrada['desafio']) || isset($entrada['firma']);
        $origen = $esMovil ? 'telefono_nfc' : 'llavero_fisico';
        $credencialValida = !$esMovil;
        if ($clave !== null) {
            $desafio = $entrada['desafio'] ?? '';
            $firma = $entrada['firma'] ?? '';
            if (is_string($desafio) && preg_match('/^[a-f0-9]{64}$/D', $desafio) &&
                is_string($firma) && preg_match('/^[a-f0-9]{16,160}$/D', $firma) && strlen($firma) % 2 === 0) {
                $pem = "-----BEGIN PUBLIC KEY-----\n" . chunk_split(base64_encode($clave), 64, "\n") . "-----END PUBLIC KEY-----";
                $credencialValida = openssl_verify(hex2bin($desafio), hex2bin($firma), $pem, OPENSSL_ALGO_SHA256) === 1 &&
                    consulta('DELETE FROM desafios_lector WHERE desafio = ? AND id_lector = ? AND expira > UTC_TIMESTAMP()',
                        [$desafio, $lector['id']])->rowCount() === 1;
            }
        }
        $titular = $credencialValida ? ($llavero['id_usuario'] ?? null) : null;
        $permitido = $activo && $titular !== null && $llavero['Estado'] === '1' && (bool)consulta(
            'SELECT 1 FROM llaveros_departamento ld
             JOIN departamentos_usuarios m ON m.id_depto = ld.id_depto AND m.id_usuario = ?
             JOIN usuarios u ON u.id = m.id_usuario AND u.estado = 1
             WHERE ld.id_llavero = ? AND ld.id_depto = ? AND ld.estado = 1',
            [$titular, $llavero['ID'], $depto]
        )->fetchColumn();
        $motivo = $permitido ? null : ($credencialValida && $llavero ? 'Sin permiso' : 'Credencial inválida');
        eventoPuerta($depto, $titular === null ? null : ['id' => $titular],
                    'validar_acceso', $permitido, $motivo, null, null, $origen);
        $db->commit();
        respuesta(['permitido' => $permitido]);
    }

    $tokenHash = token();
    if ($accion === 'cerrar') {
        consulta('DELETE FROM sesiones_departamentos WHERE token_hash = ?', [$tokenHash]);
        respuesta(['ok' => true]);
    }
    $usuario = consulta(
        'SELECT u.id, u.rol_id, u.nombre, u.apellido FROM sesiones_departamentos s JOIN usuarios u ON u.id = s.id_usuario
         WHERE s.token_hash = ? AND s.expira > UTC_TIMESTAMP() AND u.estado = 1', [$tokenHash]
    )->fetch();
    if (!$usuario) {
        throw new ApiError('Sesión vencida', 401);
    }

    if ($accion === 'llave_movil') {
        $publica = base64_decode(texto($entrada, 'clave_publica', 350), true);
        if ($publica === false || strlen($publica) !== 91) {
            throw new ApiError('Clave pública inválida', 400);
        }
        $pem = "-----BEGIN PUBLIC KEY-----\n" . chunk_split(base64_encode($publica), 64, "\n") . "-----END PUBLIC KEY-----";
        $clave = openssl_pkey_get_public($pem);
        $detalles = $clave === false ? false : openssl_pkey_get_details($clave);
        if (($detalles['ec']['curve_name'] ?? null) !== 'prime256v1') {
            throw new ApiError('Clave pública inválida', 400);
        }
        $identificador = 'movil:' . hash('sha256', $publica);
        $db->beginTransaction();
        $existente = consulta(
            'SELECT l.ID, lu.id_usuario FROM Llaveros l JOIN llaveros_moviles lm ON lm.id_llavero = l.ID
             JOIN llaveros_usuarios lu ON lu.id_llavero = l.ID WHERE l.MAC = ? AND l.eliminado_en IS NULL FOR UPDATE', [$identificador]
        )->fetch();
        if (!$existente) {
            consulta("INSERT INTO Llaveros (Nombre,MAC,Estado,creado_por,creado_como_sudo)
                      VALUES ('Llave móvil',?,'1',?,?)", [$identificador,$usuario['id'],(int)esSudo($usuario)]);
            $id = (int)$db->lastInsertId();
            consulta('INSERT INTO llaveros_usuarios (id_llavero,id_usuario) VALUES (?,?)', [$id,$usuario['id']]);
            consulta('INSERT INTO llaveros_moviles VALUES (?,?)', [$id,$publica]);
        } elseif ((int)$existente['id_usuario'] !== (int)$usuario['id']) {
            throw new ApiError('Esta llave ya tiene titular', 409);
        }
        $db->commit();
        respuesta(['identificador' => $identificador]);
    }

    if ($accion === 'capacidades') {
        respuesta(['sudo' => esSudo($usuario), 'administra' => administraDepartamentos($usuario),
                   'nombre_completo' => nombreCuenta($usuario)]);
    }

    if ($accion === 'departamentos_acceso') {
        $administra = esSudo($usuario) ? '1' :
            'EXISTS (SELECT 1 FROM departamentos_usuarios m
                     WHERE m.id_depto = d.ID AND m.id_usuario = ? AND m.rol_usuario = 2)';
        $params = esSudo($usuario) ? [] : [$usuario['id'], $usuario['id']];
        respuesta(['items' => consulta(
            'SELECT d.ID AS id, d.departamento AS nombre, ' . $administra . ' AS administra
             FROM departamentos d WHERE d.activo = 1 AND ' . alcancePuerta($usuario) . ' ORDER BY d.departamento, d.ID',
            $params
        )->fetchAll()]);
    }

    if (in_array($accion, ['estado_puerta', 'historial_puerta', 'operar_puerta'], true)) {
        $depto = entero($entrada, 'departamento');
        $operacion = $entrada['operacion'] ?? null;
        $esOperacion = $accion === 'operar_puerta';
        if ($esOperacion && !in_array($operacion, ['abrir', 'cerrar'], true)) {
            throw new ApiError('Operación de puerta inválida', 400);
        }
        $db->beginTransaction();
        if (!consulta('SELECT ID FROM departamentos WHERE ID = ? AND activo = 1 FOR UPDATE', [$depto])->fetchColumn()) {
            throw new ApiError('Departamento no disponible', 404);
        }
        $params = [$depto];
        if (!esSudo($usuario)) {
            $params[] = $usuario['id'];
        }
        $autorizado = (bool)consulta(
            'SELECT 1 FROM departamentos d WHERE d.ID = ? AND ' . alcancePuerta($usuario), $params
        )->fetchColumn();
        if (!$autorizado && !$esOperacion) {
            throw new ApiError('No tienes acceso a este departamento', 403);
        }
        consulta('INSERT IGNORE INTO puertas (id_depto) VALUES (?)', [$depto]);
        $puerta = estadoPuerta($depto);
        if (!$autorizado) {
            eventoPuerta($depto, $usuario, $operacion, false, 'Sin permiso');
            $db->commit();
            throw new ApiError('No tienes acceso a este departamento', 403);
        }
        if ($accion === 'historial_puerta') {
            $filtro = '';
            $historialParams = [$depto];
            if (isset($entrada['antes'])) {
                $antes = filter_var($entrada['antes'], FILTER_VALIDATE_INT, ['options' => ['min_range' => 1]]);
                if ($antes === false) {
                    throw new ApiError('Cursor de historial inválido', 400);
                }
                $filtro = ' AND id < ?';
                $historialParams[] = $antes;
            }
            $items = consulta(
                "SELECT id, actor, accion, exitoso, motivo, origen,
                        DATE_FORMAT(ocurrido_en, '%Y-%m-%dT%H:%i:%sZ') AS fecha
                 FROM eventos_puerta WHERE id_depto = ?" . $filtro . ' ORDER BY id DESC LIMIT 51',
                $historialParams
            )->fetchAll();
            $db->commit();
            respuesta(['items' => array_slice($items, 0, 50), 'hay_mas' => count($items) > 50]);
        }
        if ($esOperacion) {
            $abierta = $puerta['cerrar_en'] !== null;
            if (($operacion === 'abrir') === $abierta) {
                $motivo = $abierta ? 'La puerta ya está abierta' : 'La puerta ya está cerrada';
                eventoPuerta($depto, $usuario, $operacion, false, $motivo);
                $db->commit();
                throw new ApiError($motivo, 409);
            }
            if ($operacion === 'abrir') {
                $id = eventoPuerta($depto, $usuario, 'abrir', true);
                consulta('UPDATE puertas SET cerrar_en = (SELECT ocurrido_en + INTERVAL 10 SECOND
                         FROM eventos_puerta WHERE id = ?), apertura_id = ? WHERE id_depto = ?', [$id, $id, $depto]);
            } else {
                eventoPuerta($depto, $usuario, 'cerrar', true, null, null, (int)$puerta['apertura_id']);
                consulta('UPDATE puertas SET cerrar_en = NULL, apertura_id = NULL WHERE id_depto = ?', [$depto]);
            }
            $puerta = estadoPuerta($depto);
        }
        $db->commit();
        respuesta(['abierta' => $puerta['cerrar_en'] !== null,
                   'restante_ms' => (int)ceil(((int)$puerta['restante']) / 1000), 'simulada' => true]);
    }

    if ($accion === 'departamentos') {
        $sql = 'SELECT d.ID AS id, d.departamento AS nombre FROM departamentos d WHERE d.activo = 1';
        $params = [];
        if (!esSudo($usuario)) {
            $sql .= ' AND EXISTS (SELECT 1 FROM departamentos_usuarios m
                WHERE m.id_depto = d.ID AND m.id_usuario = ? AND m.rol_usuario = 2)';
            $params[] = $usuario['id'];
        }
        respuesta(['items' => consulta($sql . ' ORDER BY d.departamento, d.ID', $params)->fetchAll()]);
    }

    if ($accion === 'crear') {
        exigirSudo($usuario);
        $nombre = texto($entrada, 'nombre', 100);
        consulta('INSERT INTO departamentos (departamento) VALUES (?)', [$nombre]);
        respuesta(['id' => (int)$db->lastInsertId()], 201);
    }

    if ($accion === 'candidatos_titular') {
        exigirSudo($usuario);
        respuesta(candidatos($entrada));
    }

    if ($accion === 'desasignar_llavero') {
        $llavero = entero($entrada, 'llavero');
        $titularEsperado = entero($entrada, 'usuario');
        $db->beginTransaction();
        bloquearLlavero($llavero);
        [$permiso, $params] = alcanceDesasignacion($usuario);
        if (!consulta('SELECT 1 FROM Llaveros l WHERE l.ID = ? AND ' . $permiso, [$llavero, ...$params])->fetchColumn()) {
            throw new ApiError('No puedes desasignar esta llave móvil o este llavero con accesos fuera de tu alcance', 403);
        }
        $titular = consulta('SELECT id_usuario FROM llaveros_usuarios WHERE id_llavero = ? FOR UPDATE', [$llavero])->fetchColumn();
        if ((int)$titular !== $titularEsperado) {
            throw new ApiError('El titular cambió. Actualiza el inventario e inténtalo de nuevo.', 409);
        }
        consulta('DELETE FROM llaveros_departamento WHERE id_llavero = ?', [$llavero]);
        consulta('DELETE FROM llaveros_usuarios WHERE id_llavero = ?', [$llavero]);
        $db->commit();
        respuesta(['ok' => true]);
    }

    if (in_array($accion, ['inventario_llaveros', 'crear_llavero', 'titular_llavero',
                          'estado_general_llavero', 'eliminar_llavero'], true)) {
        $sudo = esSudo($usuario);
        if ($accion === 'inventario_llaveros') {
            if (!$sudo && !administraDepartamentos($usuario)) {
                throw new ApiError('No administras departamentos activos', 403);
            }
            $condiciones = ['l.eliminado_en IS NULL'];
            $params = [];
            $idUsuario = null;
            if (!$sudo) {
                $condiciones[] = 'EXISTS (SELECT 1 FROM departamentos_usuarios m
                    WHERE m.id_depto = l.depto_gestion AND m.id_usuario = ? AND m.rol_usuario = 2 AND dg.activo = 1)';
                $params[] = $usuario['id'];
            }
            if (isset($entrada['departamento'])) {
                $depto = entero($entrada, 'departamento');
                departamento($usuario, $depto, false);
                $condiciones[] = $sudo ? '(l.depto_gestion = ? OR l.depto_gestion IS NULL)' : 'l.depto_gestion = ?';
                $params[] = $depto;
            }
            if (isset($entrada['correo'])) {
                exigirSudo($usuario);
                $idUsuario = usuarioPorCorreo($entrada, false);
                $condiciones[] = 'lu.id_usuario = ?';
                $params[] = $idUsuario;
            } elseif (($entrada['sin_titular'] ?? '') === '1') {
                $condiciones[] = 'lu.id_usuario IS NULL AND lm.id_llavero IS NULL';
            }
            $patron = patronBusqueda($entrada);
            if ($patron !== '%%') {
                $alcanceBusqueda = $sudo ? '' : ' AND EXISTS (SELECT 1 FROM departamentos_usuarios m
                    WHERE m.id_depto = d.ID AND m.id_usuario = ? AND m.rol_usuario = 2 AND d.activo = 1)';
                $condiciones[] = "(l.Nombre LIKE ? ESCAPE '!' OR u.email LIKE ? ESCAPE '!' OR dg.departamento LIKE ? ESCAPE '!'
                    OR EXISTS (SELECT 1 FROM llaveros_departamento ld JOIN departamentos d ON d.ID = ld.id_depto
                               WHERE ld.id_llavero = l.ID AND d.departamento LIKE ? ESCAPE '!'$alcanceBusqueda))";
                array_push($params, $patron, $patron, $patron, $patron);
                if (!$sudo) {
                    $params[] = $usuario['id'];
                }
            }
            $filtro = ' WHERE ' . implode(' AND ', $condiciones);
            [$permiso, $paramsPermiso] = alcanceDesasignacion($usuario);
            respuesta(['items' => consulta(
                'SELECT l.ID AS id, l.Nombre AS nombre, l.MAC AS identificador, l.Estado AS general,
                        lm.id_llavero IS NOT NULL AS movil, u.email AS titular, lu.id_usuario AS titular_id,
                        (lu.id_usuario IS NOT NULL AND ' . $permiso . ') AS puede_desasignar,
                        dg.departamento AS departamento_gestion, l.estado_inicial_depto, l.depto_gestion,
                        CASE WHEN l.creado_como_sudo = 0 THEN 1 ELSE 0 END AS creado_por_administrador
                 FROM Llaveros l LEFT JOIN llaveros_usuarios lu ON lu.id_llavero = l.ID
                 LEFT JOIN usuarios u ON u.id = lu.id_usuario
                 LEFT JOIN llaveros_moviles lm ON lm.id_llavero = l.ID
                 LEFT JOIN departamentos dg ON dg.ID = l.depto_gestion' . $filtro . ' ORDER BY l.Nombre, l.ID', [...$paramsPermiso, ...$params]
            )->fetchAll(), 'usuario' => $idUsuario]);
        }

        $db->beginTransaction();
        if ($accion === 'crear_llavero') {
            $depto = isset($entrada['departamento']) ? entero($entrada, 'departamento') : null;
            if (!$sudo && ($depto === null || isset($entrada['correo']))) {
                throw new ApiError('Registra el llavero sin titular en un departamento que administras', 403);
            }
            if ($depto !== null) {
                departamento($usuario, $depto, true);
            }
            $titular = isset($entrada['correo']) ? usuarioPorCorreo($entrada) : null;
            $llavero = crearLlaveroFisico($entrada, $usuario, $depto, $depto === null ? null : estado($entrada));
            if ($titular !== null) {
                consulta('INSERT INTO llaveros_usuarios (id_usuario, id_llavero) VALUES (?, ?)', [$titular, $llavero]);
            }
        } else {
            if ($accion !== 'eliminar_llavero') {
                exigirSudo($usuario);
            }
            $llavero = entero($entrada, 'llavero');
            $datosLlavero = bloquearLlavero($llavero);
            if ($accion === 'eliminar_llavero') {
                if (!$sudo) {
                    if ($datosLlavero['depto_gestion'] === null || $datosLlavero['creado_como_sudo'] === null ||
                        (int)$datosLlavero['creado_como_sudo'] !== 0) {
                        throw new ApiError('Solo Sudo puede eliminar este llavero', 403);
                    }
                    departamento($usuario, (int)$datosLlavero['depto_gestion'], false);
                }
                consulta("UPDATE Llaveros SET Estado = '0', eliminado_en = UTC_TIMESTAMP(6), eliminado_por = ? WHERE ID = ?",
                         [$usuario['id'], $llavero]);
                consulta('DELETE FROM llaveros_departamento WHERE id_llavero = ?', [$llavero]);
            } elseif ($accion === 'estado_general_llavero') {
                consulta('UPDATE Llaveros SET Estado = ? WHERE ID = ?', [estado($entrada), $llavero]);
            } else {
                if (consulta('SELECT 1 FROM llaveros_moviles WHERE id_llavero = ?', [$llavero])->fetchColumn()) {
                    throw new ApiError('La llave móvil pertenece al dispositivo que la registró', 409);
                }
                $porId = array_key_exists('usuario', $entrada);
                if ((!$porId && !array_key_exists('correo', $entrada)) || !array_key_exists('titular_actual', $entrada)) {
                    throw new ApiError('Indica el titular actual y el destino del llavero', 400);
                }
                if ($porId) {
                    $titular = entero($entrada, 'usuario');
                    if (!consulta('SELECT id FROM usuarios WHERE id = ? AND estado = 1', [$titular])->fetchColumn()) {
                        throw new ApiError('La cuenta ya no está disponible', 404);
                    }
                } else {
                    $titular = $entrada['correo'] === null ? null : usuarioPorCorreo($entrada);
                }
                $actual = consulta(
                    'SELECT u.id, u.email FROM llaveros_usuarios lu JOIN usuarios u ON u.id = lu.id_usuario
                     WHERE lu.id_llavero = ? FOR UPDATE', [$llavero]
                )->fetch();
                if (($actual ? $actual['email'] : null) !== $entrada['titular_actual']) {
                    throw new ApiError('El titular cambió. Actualiza el inventario e inténtalo de nuevo.', 409);
                }
                if (($actual ? (int)$actual['id'] : null) !== $titular) {
                    consulta('DELETE FROM llaveros_departamento WHERE id_llavero = ?', [$llavero]);
                    consulta('DELETE FROM llaveros_usuarios WHERE id_llavero = ?', [$llavero]);
                    if ($titular !== null) {
                        consulta('INSERT INTO llaveros_usuarios (id_usuario, id_llavero) VALUES (?, ?)', [$titular, $llavero]);
                    }
                }
            }
        }
        $db->commit();
        respuesta(['ok' => true, 'id' => $llavero], $accion === 'crear_llavero' ? 201 : 200);
    }

    $depto = entero($entrada, 'departamento');
    $db->beginTransaction();
    departamento($usuario, $depto, !$lectura);

    if ($accion === 'candidatos') {
        rolAsignable($usuario, $entrada);
        respuesta(candidatos($entrada, $depto));
    }

    if ($accion === 'miembros') {
        respuesta(['items' => consulta(
            'SELECT u.id, u.nombre, u.apellido, m.rol_usuario AS rol, r.Nombre AS nombre_rol
             FROM departamentos_usuarios m JOIN usuarios u ON u.id = m.id_usuario
             JOIN Roles r ON r.ID = m.rol_usuario WHERE m.id_depto = ?
             ORDER BY u.nombre, u.apellido, u.id', [$depto]
        )->fetchAll()]);
    }

    if ($accion === 'quitar_miembro') {
        $miembro = entero($entrada, 'usuario');
        $rol = consulta('SELECT rol_usuario FROM departamentos_usuarios WHERE id_depto = ? AND id_usuario = ?',
                        [$depto, $miembro])->fetchColumn();
        if ($rol === false) {
            throw new ApiError('El usuario ya no pertenece al departamento', 404);
        }
        if ((int)$rol !== 3) {
            exigirSudo($usuario);
        }
        consulta(
            'UPDATE llaveros_departamento ld JOIN llaveros_usuarios lu ON lu.id_llavero = ld.id_llavero
             SET ld.estado = 0 WHERE ld.id_depto = ? AND lu.id_usuario = ?', [$depto, $miembro]
        );
        consulta('DELETE FROM departamentos_usuarios WHERE id_depto = ? AND id_usuario = ?', [$depto, $miembro]);
        $db->commit();
        respuesta(['ok' => true]);
    }

    if ($accion === 'baja') {
        exigirSudo($usuario);
        consulta('UPDATE departamentos SET activo = 0 WHERE ID = ?', [$depto]);
    } else {
        if ($accion === 'asignar') {
            $rol = rolAsignable($usuario, $entrada);
            $porId = array_key_exists('usuario', $entrada);
            $cambiarRol = ($entrada['cambiar_rol'] ?? false) === true;
            if ($cambiarRol) {
                exigirSudo($usuario);
            }
            if ($porId) {
                $miembro = entero($entrada, 'usuario');
                if (!consulta('SELECT id FROM usuarios WHERE id = ? AND estado = 1', [$miembro])->fetchColumn()) {
                    throw new ApiError('La cuenta ya no está disponible', 404);
                }
            } else {
                $email = texto($entrada, 'email', 100);
                $coincidencias = consulta('SELECT id FROM usuarios WHERE email = ? AND estado = 1 LIMIT 2', [$email])->fetchAll();
                if (count($coincidencias) !== 1) {
                    throw new ApiError('No se encontró una cuenta activa con ese correo', 404);
                }
                $miembro = (int)$coincidencias[0]['id'];
            }
            $actual = consulta(
                'SELECT rol_usuario FROM departamentos_usuarios WHERE id_depto = ? AND id_usuario = ?',
                [$depto, $miembro]
            )->fetchColumn();
            if ($actual !== false && $porId && !$cambiarRol) {
                throw new ApiError('La cuenta ya pertenece a este departamento', 409);
            }
            if ($actual === false && $cambiarRol) {
                throw new ApiError('La cuenta ya no pertenece a este departamento', 409);
            }
            if ($rol === 2 && consulta(
                'SELECT 1 FROM departamentos_usuarios WHERE id_depto = ? AND rol_usuario = 2 AND id_usuario <> ?',
                [$depto, $miembro]
            )->fetchColumn()) {
                throw new ApiError('El departamento ya tiene administrador', 409);
            }
            if ($actual === false) {
                consulta('INSERT INTO departamentos_usuarios (id_depto,id_usuario,rol_usuario) VALUES (?,?,?)', [$depto,$miembro,$rol]);
            } elseif ((int)$actual !== $rol) {
                exigirSudo($usuario);
                consulta('UPDATE departamentos_usuarios SET rol_usuario = ? WHERE id_depto = ? AND id_usuario = ?', [$rol,$depto,$miembro]);
            }
        } else {
            $miembro = entero($entrada, 'usuario');
            exigirMiembro($depto, $miembro);
            if ($accion === 'destinos_llavero') {
                respuesta(['items' => consulta(
                    'SELECT ID AS id, departamento AS nombre FROM departamentos WHERE ID = ?', [$depto]
                )->fetchAll()]);
            }
            if ($accion === 'llaveros') {
                [$permiso, $paramsPermiso] = alcanceDesasignacion($usuario);
                respuesta(['items' => consulta(
                    'SELECT l.ID AS id, l.Nombre AS nombre, l.Estado AS general,
                            COALESCE(ld.estado, 0) AS especifico, ld.id_llavero IS NOT NULL AS tiene_permiso,
                            (' . $permiso . ') AS puede_desasignar
                     FROM llaveros_usuarios lu JOIN Llaveros l ON l.ID = lu.id_llavero
                     LEFT JOIN llaveros_departamento ld ON ld.id_llavero = l.ID AND ld.id_depto = ?
                     WHERE lu.id_usuario = ? AND l.eliminado_en IS NULL ORDER BY l.Nombre, l.ID', [...$paramsPermiso, $depto, $miembro]
                )->fetchAll()]);
            }
            if ($accion === 'registrar_llavero') {
                if (!consulta('SELECT id FROM usuarios WHERE id = ? AND estado = 1', [$miembro])->fetchColumn()) {
                    throw new ApiError('El titular debe tener una cuenta activa', 404);
                }
                if (array_key_exists('destinos', $entrada) &&
                    $entrada['destinos'] !== [$depto]) {
                    throw new ApiError('El registro solo habilita el departamento abierto', 400);
                }
                $existente = array_key_exists('llavero', $entrada);
                $estadoInicial = 1;
                if ($existente) {
                    $llavero = entero($entrada, 'llavero');
                    $datosLlavero = bloquearLlavero($llavero);
                    $gestion = $datosLlavero['depto_gestion'];
                    if (!esSudo($usuario) && ($gestion === null || (int)$gestion !== $depto)) {
                        throw new ApiError('El llavero no pertenece al inventario de este departamento', 403);
                    }
                    if (consulta('SELECT 1 FROM llaveros_moviles WHERE id_llavero = ?', [$llavero])->fetchColumn()) {
                        throw new ApiError('Selecciona un llavero físico', 409);
                    }
                    if (consulta('SELECT 1 FROM llaveros_usuarios WHERE id_llavero = ? FOR UPDATE', [$llavero])->fetchColumn()) {
                        throw new ApiError('El llavero ya tiene titular. Elige otro del inventario.', 409);
                    }
                    if ($gestion === null) {
                        consulta('UPDATE Llaveros SET depto_gestion = ?, estado_inicial_depto = 1 WHERE ID = ?',
                                 [$depto, $llavero]);
                    } elseif ((int)$gestion === $depto) {
                        $estadoInicial = (int)$datosLlavero['estado_inicial_depto'];
                    }
                    consulta('DELETE FROM llaveros_departamento WHERE id_llavero = ?', [$llavero]);
                } else {
                    exigirSudo($usuario);
                    $llavero = crearLlaveroFisico($entrada, $usuario, $depto, 1);
                }
                consulta('INSERT INTO llaveros_usuarios (id_usuario, id_llavero) VALUES (?, ?)', [$miembro, $llavero]);
                fijarPermisoLlavero($llavero, $depto, $estadoInicial);
                $db->commit();
                respuesta(['ok' => true, 'id' => $llavero], $existente ? 200 : 201);
            }
            if ($accion === 'agregar_llavero') {
                $identificador = texto($entrada, 'identificador', 255);
                $llavero = consulta('SELECT ID FROM Llaveros WHERE MAC = ? AND eliminado_en IS NULL FOR UPDATE', [$identificador])->fetchColumn();
                $nuevo = !$llavero;
                if ($nuevo) {
                    exigirSudo($usuario);
                    $llavero = crearLlaveroFisico($entrada, $usuario, $depto, 1);
                }
                $titular = consulta('SELECT id_usuario FROM llaveros_usuarios WHERE id_llavero = ? FOR UPDATE', [$llavero])->fetchColumn();
                if ($titular === false) {
                    if (!$nuevo) {
                        throw new ApiError('Sudo debe asignar el titular desde el inventario', 403);
                    }
                    consulta('INSERT INTO llaveros_usuarios (id_usuario,id_llavero) VALUES (?,?)', [$miembro,$llavero]);
                } elseif ((int)$titular !== $miembro) {
                    throw new ApiError('El llavero ya tiene titular', 409);
                }
                if (!consulta('SELECT 1 FROM llaveros_departamento WHERE id_llavero = ? AND id_depto = ?', [$llavero,$depto])->fetchColumn()) {
                    consulta('INSERT INTO llaveros_departamento (id_llavero,id_depto,estado) VALUES (?,?,1)', [$llavero,$depto]);
                }
            } else {
                $llavero = entero($entrada, 'llavero');
                $nivel = $entrada['nivel'] ?? '';
                $estado = estado($entrada);
                if (!in_array($nivel, ['general', 'departamento'], true)) {
                    throw new ApiError('Nivel inválido', 400);
                }
                bloquearLlavero($llavero);
                if (!consulta(
                    'SELECT 1 FROM llaveros_usuarios WHERE id_llavero = ? AND id_usuario = ? FOR UPDATE',
                    [$llavero, $miembro]
                )->fetchColumn()) {
                    throw new ApiError('Llavero fuera de esta membresía', 404);
                }
                if ($nivel === 'general') {
                    exigirSudo($usuario);
                    consulta('UPDATE Llaveros SET Estado = ? WHERE ID = ?', [$estado,$llavero]);
                } else {
                    fijarPermisoLlavero($llavero, $depto, $estado);
                }
            }
        }
    }
    $db->commit();
    respuesta(['ok' => true]);
} catch (Throwable $error) {
    if (isset($db) && $db->inTransaction()) {
        $db->rollBack();
    }
    if ($error instanceof ApiError) {
        respuesta(['error' => $error->getMessage()], $error->getCode());
    }
    if ($error instanceof JsonException) {
        respuesta(['error' => 'JSON inválido'], 400);
    }
    if ($error instanceof PDOException && in_array((int)($error->errorInfo[1] ?? 0), [1062, 1205, 1213], true)) {
        respuesta(['error' => 'La operación entra en conflicto con una asignación existente. Actualiza e inténtalo de nuevo.'], 409);
    }
    error_log('Appiot departamentos: ' . get_class($error) . ' (' . $error->getCode() . ')');
    respuesta(['error' => 'Error interno'], 500);
}
