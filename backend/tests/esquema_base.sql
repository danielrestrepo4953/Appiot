CREATE DATABASE App_iot CHARACTER SET utf8mb4;
USE App_iot;
CREATE TABLE Roles (ID INT PRIMARY KEY, Nombre VARCHAR(100) NOT NULL) ENGINE=InnoDB;
CREATE TABLE usuarios (
    id INT PRIMARY KEY, email VARCHAR(100) NOT NULL, clave VARCHAR(100),
    nombre VARCHAR(100) NOT NULL, apellido VARCHAR(100), estado INT, rol_id INT,
    FOREIGN KEY (rol_id) REFERENCES Roles(ID)
) ENGINE=InnoDB;
CREATE TABLE departamentos (
    ID INT AUTO_INCREMENT PRIMARY KEY, departamento VARCHAR(100) NOT NULL
) ENGINE=InnoDB;
CREATE TABLE departamentos_usuarios (
    id_depto INT NOT NULL, id_usuario INT NOT NULL, rol_usuario INT NOT NULL,
    FOREIGN KEY (id_depto) REFERENCES departamentos(ID),
    FOREIGN KEY (id_usuario) REFERENCES usuarios(id),
    FOREIGN KEY (rol_usuario) REFERENCES Roles(ID)
) ENGINE=InnoDB;
CREATE TABLE Llaveros (
    ID INT AUTO_INCREMENT PRIMARY KEY, Nombre VARCHAR(255) NOT NULL,
    MAC VARCHAR(255) NOT NULL, Estado VARCHAR(255) NOT NULL
) ENGINE=InnoDB;
CREATE TABLE llaveros_usuarios (id_usuario INT NOT NULL, id_llavero INT NOT NULL) ENGINE=InnoDB;
CREATE TABLE llaveros_departamento (
    id_llavero INT NOT NULL, id_depto INT NOT NULL, estado INT NOT NULL,
    FOREIGN KEY (id_llavero) REFERENCES Llaveros(ID),
    FOREIGN KEY (id_depto) REFERENCES departamentos(ID)
) ENGINE=InnoDB;

INSERT INTO Roles VALUES (1,'Sudo'), (2,'Administrador'), (3,'Usuario');
INSERT INTO usuarios VALUES
    (1,'sudo@example.test','clave-prueba','Sudo',NULL,1,1),
    (2,'admin@example.test','clave-prueba','Admin',NULL,1,NULL),
    (3,'persona@example.test','clave-prueba','Persona',NULL,1,NULL),
    (4,'otra@example.test','clave-prueba','Otra',NULL,1,NULL),
    (5,'inactiva@example.test','clave-prueba','Inactiva',NULL,0,1);
