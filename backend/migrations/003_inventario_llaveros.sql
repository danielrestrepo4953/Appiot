ALTER TABLE Llaveros
    ADD creado_por INT NULL,
    ADD creado_como_sudo TINYINT NULL CHECK (creado_como_sudo IN (0,1)),
    ADD depto_gestion INT NULL,
    ADD estado_inicial_depto TINYINT NULL CHECK (estado_inicial_depto IN (0,1)),
    ADD eliminado_en DATETIME(6) NULL,
    ADD eliminado_por INT NULL,
    ADD CONSTRAINT llavero_creador FOREIGN KEY (creado_por) REFERENCES usuarios(id) ON DELETE SET NULL,
    ADD CONSTRAINT llavero_departamento_gestion FOREIGN KEY (depto_gestion) REFERENCES departamentos(ID),
    ADD CONSTRAINT llavero_autor_baja FOREIGN KEY (eliminado_por) REFERENCES usuarios(id) ON DELETE SET NULL;
