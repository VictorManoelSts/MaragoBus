ALTER TABLE usuarios
    ADD COLUMN habilitado boolean NOT NULL DEFAULT true,
    ADD COLUMN bloqueado boolean NOT NULL DEFAULT false;
