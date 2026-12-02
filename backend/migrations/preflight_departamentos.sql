-- Run against a staging copy. Every query should return zero rows.
SELECT id_depto, id_usuario, COUNT(*) AS duplicados
FROM departamentos_usuarios GROUP BY id_depto, id_usuario HAVING COUNT(*) > 1;

SELECT id_depto, COUNT(*) AS administradores
FROM departamentos_usuarios WHERE rol_usuario = 2 GROUP BY id_depto HAVING COUNT(*) > 1;

SELECT MAC COLLATE utf8mb4_bin AS identificador, COUNT(*) AS duplicados
FROM Llaveros GROUP BY MAC COLLATE utf8mb4_bin HAVING COUNT(*) > 1;

SELECT ID FROM Llaveros
WHERE Estado NOT IN ('0', '1') OR MAC LIKE 'movil:%' OR TRIM(MAC) = '' OR BINARY MAC <> BINARY TRIM(MAC);

SELECT id_llavero, COUNT(*) AS titulares
FROM llaveros_usuarios GROUP BY id_llavero HAVING COUNT(*) > 1;

SELECT lu.id_llavero FROM llaveros_usuarios lu
LEFT JOIN usuarios u ON u.id = lu.id_usuario LEFT JOIN Llaveros l ON l.ID = lu.id_llavero
WHERE u.id IS NULL OR l.ID IS NULL;

SELECT id_llavero, id_depto, COUNT(*) AS duplicados
FROM llaveros_departamento GROUP BY id_llavero, id_depto HAVING COUNT(*) > 1;

SELECT id_llavero, id_depto FROM llaveros_departamento WHERE estado NOT IN (0, 1);
