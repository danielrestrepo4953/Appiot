CREATE TABLE puertas (
    id_depto INT PRIMARY KEY,
    cerrar_en DATETIME(6) NULL,
    apertura_id BIGINT UNSIGNED NULL,
    FOREIGN KEY (id_depto) REFERENCES departamentos(ID)
) ENGINE=InnoDB;

CREATE TABLE eventos_puerta (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    id_depto INT NOT NULL,
    id_usuario INT NULL,
    actor VARCHAR(205) NOT NULL,
    accion ENUM('abrir', 'cerrar', 'cierre_automatico') NOT NULL,
    exitoso TINYINT NOT NULL CHECK (exitoso IN (0,1)),
    motivo VARCHAR(100) NULL,
    ocurrido_en DATETIME(6) NOT NULL,
    apertura_id BIGINT UNSIGNED NULL,
    INDEX historial_departamento (id_depto, id),
    FOREIGN KEY (id_depto) REFERENCES puertas(id_depto),
    FOREIGN KEY (id_usuario) REFERENCES usuarios(id) ON DELETE SET NULL,
    FOREIGN KEY (apertura_id) REFERENCES eventos_puerta(id)
) ENGINE=InnoDB;
