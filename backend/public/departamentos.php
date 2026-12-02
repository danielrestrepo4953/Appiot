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

try {
    $accion = $_GET['accion'] ?? '';
    $lecturas = ['departamentos', 'miembros', 'llaveros'];
    $escrituras = ['sesion', 'cerrar', 'crear', 'baja', 'asignar', 'agregar_llavero', 'estado_llavero', 'desafio', 'validar', 'llave_movil'];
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
            'SELECT id, clave, rol_id, estado FROM usuarios WHERE email = ? LIMIT 2', [$email]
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
        $administra = esSudo($usuario) || (bool)consulta(
            'SELECT 1 FROM departamentos_usuarios m JOIN departamentos d ON d.ID = m.id_depto
             WHERE m.id_usuario = ? AND m.rol_usuario = 2 AND d.activo = 1 LIMIT 1', [$usuario['id']]
        )->fetchColumn();
        respuesta(['token' => $token, 'sudo' => esSudo($usuario), 'administra' => $administra, 'usuario' => (int)$usuario['id']]);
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
        $clave = consulta(
            'SELECT lm.clave_publica FROM llaveros_moviles lm JOIN Llaveros l ON l.ID = lm.id_llavero WHERE l.MAC = ?',
            [$identificador]
        )->fetchColumn();
        if ($clave !== false) {
            $desafio = $entrada['desafio'] ?? '';
            $firma = $entrada['firma'] ?? '';
            if (!is_string($desafio) || !preg_match('/^[a-f0-9]{64}$/D', $desafio) ||
                !is_string($firma) || !preg_match('/^[a-f0-9]{16,160}$/D', $firma) || strlen($firma) % 2) {
                respuesta(['permitido' => false]);
            }
            $pem = "-----BEGIN PUBLIC KEY-----\n" . chunk_split(base64_encode($clave), 64, "\n") . "-----END PUBLIC KEY-----";
            if (openssl_verify(hex2bin($desafio), hex2bin($firma), $pem, OPENSSL_ALGO_SHA256) !== 1 ||
                consulta('DELETE FROM desafios_lector WHERE desafio = ? AND id_lector = ? AND expira > UTC_TIMESTAMP()',
                    [$desafio, $lector['id']])->rowCount() !== 1) {
                respuesta(['permitido' => false]);
            }
        } elseif (str_starts_with($identificador, 'movil:') || isset($entrada['desafio']) || isset($entrada['firma'])) {
            respuesta(['permitido' => false]);
        }
        $permitido = consulta(
            "SELECT CASE WHEN l.Estado <> '1' THEN 0 ELSE EXISTS (
                SELECT 1 FROM llaveros_departamento ld
                JOIN departamentos d ON d.ID = ld.id_depto AND d.activo = 1
                JOIN llaveros_usuarios lu ON lu.id_llavero = ld.id_llavero
                JOIN departamentos_usuarios m ON m.id_depto = d.ID AND m.id_usuario = lu.id_usuario
                JOIN usuarios u ON u.id = lu.id_usuario AND u.estado = 1
                WHERE ld.id_llavero = l.ID AND ld.id_depto = ? AND ld.estado = 1
             ) END FROM Llaveros l WHERE l.MAC = ?", [$lector['id_depto'], $identificador]
        )->fetchColumn();
        respuesta(['permitido' => (bool)$permitido]);
    }

    $tokenHash = token();
    if ($accion === 'cerrar') {
        consulta('DELETE FROM sesiones_departamentos WHERE token_hash = ?', [$tokenHash]);
        respuesta(['ok' => true]);
    }
    $usuario = consulta(
        'SELECT u.id, u.rol_id FROM sesiones_departamentos s JOIN usuarios u ON u.id = s.id_usuario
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
             JOIN llaveros_usuarios lu ON lu.id_llavero = l.ID WHERE l.MAC = ? FOR UPDATE', [$identificador]
        )->fetch();
        if (!$existente) {
            consulta("INSERT INTO Llaveros (Nombre,MAC,Estado) VALUES ('Llave móvil',?,'1')", [$identificador]);
            $id = (int)$db->lastInsertId();
            consulta('INSERT INTO llaveros_usuarios (id_llavero,id_usuario) VALUES (?,?)', [$id,$usuario['id']]);
            consulta('INSERT INTO llaveros_moviles VALUES (?,?)', [$id,$publica]);
        } elseif ((int)$existente['id_usuario'] !== (int)$usuario['id']) {
            throw new ApiError('Esta llave ya tiene titular', 409);
        }
        $db->commit();
        respuesta(['identificador' => $identificador]);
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

    $depto = entero($entrada, 'departamento');
    $db->beginTransaction();
    departamento($usuario, $depto, !$lectura);

    if ($accion === 'miembros') {
        respuesta(['items' => consulta(
            'SELECT u.id, u.nombre, u.apellido, m.rol_usuario AS rol, r.Nombre AS nombre_rol
             FROM departamentos_usuarios m JOIN usuarios u ON u.id = m.id_usuario
             JOIN Roles r ON r.ID = m.rol_usuario WHERE m.id_depto = ?
             ORDER BY u.nombre, u.apellido, u.id', [$depto]
        )->fetchAll()]);
    }

    if ($accion === 'baja') {
        exigirSudo($usuario);
        consulta('UPDATE departamentos SET activo = 0 WHERE ID = ?', [$depto]);
    } else {
        if ($accion === 'asignar') {
            $rol = entero($entrada, 'rol');
            if ($rol !== 3 && ($rol !== 2 || !esSudo($usuario))) {
                throw new ApiError('No puedes asignar ese rol', 403);
            }
            $email = texto($entrada, 'email', 100);
            $coincidencias = consulta('SELECT id FROM usuarios WHERE email = ? AND estado = 1 LIMIT 2', [$email])->fetchAll();
            if (count($coincidencias) !== 1) {
                throw new ApiError('No se encontró una cuenta activa con ese correo', 404);
            }
            $miembro = (int)$coincidencias[0]['id'];
            $actual = consulta(
                'SELECT rol_usuario FROM departamentos_usuarios WHERE id_depto = ? AND id_usuario = ?',
                [$depto, $miembro]
            )->fetchColumn();
            if ($actual === false) {
                consulta('INSERT INTO departamentos_usuarios (id_depto,id_usuario,rol_usuario) VALUES (?,?,?)', [$depto,$miembro,$rol]);
            } elseif ((int)$actual !== $rol) {
                exigirSudo($usuario);
                consulta('UPDATE departamentos_usuarios SET rol_usuario = ? WHERE id_depto = ? AND id_usuario = ?', [$rol,$depto,$miembro]);
            }
        } else {
            $miembro = entero($entrada, 'usuario');
            exigirMiembro($depto, $miembro);
            if ($accion === 'llaveros') {
                respuesta(['items' => consulta(
                    'SELECT l.ID AS id, l.Nombre AS nombre, l.Estado AS general, ld.estado AS especifico
                     FROM llaveros_usuarios lu JOIN Llaveros l ON l.ID = lu.id_llavero
                     JOIN llaveros_departamento ld ON ld.id_llavero = l.ID
                     WHERE lu.id_usuario = ? AND ld.id_depto = ? ORDER BY l.Nombre, l.ID', [$miembro,$depto]
                )->fetchAll()]);
            }
            if ($accion === 'agregar_llavero') {
                $identificador = texto($entrada, 'identificador', 255);
                $nombre = texto($entrada, 'nombre', 255);
                $llavero = consulta('SELECT ID FROM Llaveros WHERE MAC = ? FOR UPDATE', [$identificador])->fetchColumn();
                if (!$llavero) {
                    if (str_starts_with($identificador, 'movil:')) {
                        throw new ApiError('La llave móvil todavía no está registrada', 404);
                    }
                    consulta("INSERT INTO Llaveros (Nombre,MAC,Estado) VALUES (?,?,'1')", [$nombre,$identificador]);
                    $llavero = (int)$db->lastInsertId();
                }
                $titular = consulta('SELECT id_usuario FROM llaveros_usuarios WHERE id_llavero = ? FOR UPDATE', [$llavero])->fetchColumn();
                if ($titular === false) {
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
                if (!consulta(
                    'SELECT 1 FROM llaveros_departamento ld JOIN llaveros_usuarios lu ON lu.id_llavero = ld.id_llavero
                     WHERE ld.id_depto = ? AND ld.id_llavero = ? AND lu.id_usuario = ?', [$depto,$llavero,$miembro]
                )->fetchColumn()) {
                    throw new ApiError('Llavero fuera de esta membresía', 404);
                }
                if ($nivel === 'general') {
                    exigirSudo($usuario);
                    consulta('UPDATE Llaveros SET Estado = ? WHERE ID = ?', [$estado,$llavero]);
                } else {
                    consulta('UPDATE llaveros_departamento SET estado = ? WHERE id_depto = ? AND id_llavero = ?', [$estado,$depto,$llavero]);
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
