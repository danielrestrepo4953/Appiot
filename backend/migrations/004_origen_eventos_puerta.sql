ALTER TABLE eventos_puerta
    MODIFY accion ENUM('abrir', 'cerrar', 'cierre_automatico', 'validar_acceso') NOT NULL,
    ADD origen ENUM('app_movil', 'telefono_nfc', 'llavero_fisico', 'sistema') NULL;
