-- Run on a staging copy first. MariaDB DDL commits each statement.
-- Duplicate rows, orphaned owners, and IDs used by external readers must be resolved before applying.
ALTER TABLE departamentos ADD activo TINYINT NOT NULL DEFAULT 1 CHECK (activo IN (0,1));

ALTER TABLE departamentos_usuarios
    ADD administrador_depto INT AS (CASE WHEN rol_usuario = 2 THEN id_depto ELSE NULL END) PERSISTENT,
    ADD UNIQUE KEY miembro_depto (id_depto, id_usuario),
    ADD UNIQUE KEY un_administrador (administrador_depto),
    ADD KEY departamentos_del_usuario (id_usuario, rol_usuario);

ALTER TABLE Llaveros
    MODIFY MAC VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    ADD UNIQUE KEY identificador_llavero (MAC),
    ADD CONSTRAINT estado_general_valido CHECK (Estado IN ('0','1'));

ALTER TABLE llaveros_usuarios
    ADD PRIMARY KEY (id_llavero),
    ADD KEY llaveros_del_usuario (id_usuario),
    ADD CONSTRAINT propietario_usuario FOREIGN KEY (id_usuario) REFERENCES usuarios(id),
    ADD CONSTRAINT propietario_llavero FOREIGN KEY (id_llavero) REFERENCES Llaveros(ID);

ALTER TABLE llaveros_departamento
    ADD UNIQUE KEY estado_por_depto (id_llavero, id_depto),
    ADD CONSTRAINT estado_departamento_valido CHECK (estado IN (0,1));

CREATE TABLE sesiones_departamentos (
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    id_usuario INT NOT NULL,
    expira DATETIME NOT NULL,
    INDEX (expira),
    FOREIGN KEY (id_usuario) REFERENCES usuarios(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE lectores_departamento (
    id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    id_depto INT NOT NULL,
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    FOREIGN KEY (id_depto) REFERENCES departamentos(ID)
) ENGINE=InnoDB;

CREATE TABLE llaveros_moviles (
    id_llavero INT PRIMARY KEY,
    clave_publica VARBINARY(256) NOT NULL,
    FOREIGN KEY (id_llavero) REFERENCES Llaveros(ID) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE desafios_lector (
    desafio CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    id_lector VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    expira DATETIME NOT NULL,
    INDEX (expira),
    FOREIGN KEY (id_lector) REFERENCES lectores_departamento(id) ON DELETE CASCADE
) ENGINE=InnoDB;
