ALTER TABLE solicitacoes_cadastro
    ADD COLUMN curso_ofertado_id UUID REFERENCES cursos_ofertados(id),
    ADD COLUMN semestre_atual INTEGER CHECK (semestre_atual > 0),
    ADD COLUMN ponto_embarque_padrao_id UUID REFERENCES pontos_embarque(id);
